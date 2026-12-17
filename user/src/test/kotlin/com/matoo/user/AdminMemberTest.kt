package com.matoo.user

import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.audit.Reason
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.PostgresTest
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.MemberFilter
import com.matoo.user.application.model.MemberSort
import com.matoo.user.application.model.MemberStatus
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.out.AdminMemberPort
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.application.service.AdminMemberApplicationService
import com.matoo.user.application.service.MemberChangeLock
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.LinkOutcome
import com.matoo.user.domain.model.user.User
import com.matoo.user.support.RecordingSessions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What administrators do to members, on the migrated PostgreSQL schema; only the session store is a fake. */
@PostgresTest
class AdminMemberTest {
    @Autowired
    lateinit var port: AdminMemberPort

    @Autowired
    lateinit var commands: UserCommandPort

    @Autowired
    lateinit var queries: UserQueryPort

    @Autowired
    lateinit var audit: AuditPort

    @Autowired
    lateinit var users: UserUseCase

    @Autowired
    lateinit var encoder: PasswordEncoder

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val reason = Reason.parse("spam")
    private val newest = Sort.desc(MemberSort.CREATED_AT)

    @BeforeEach
    fun members() {
        jdbc.execute("delete from user_identities")
        jdbc.execute("delete from users")
        jdbc.execute("delete from outbox_events")
        // Not a DELETE, which the table refuses.
        jdbc.execute("truncate admin_audit_log")
        for ((i, id) in listOf("root", "other", "kim", "lee").withIndex()) {
            jdbc.update(
                "insert into users (id, email, nickname, password_hash, created_at, updated_at) values (?, ?, ?, ?, ?::timestamptz, now())",
                id,
                "$id@example.com",
                "Nick_$id",
                encoder.encode(PASSWORD),
                "2026-12-0${i + 1}T00:00:00Z",
            )
        }
        jdbc.update("update users set role = 'admin' where id in ('root', 'other')")
    }

    private fun service(
        sessions: SessionPort = RecordingSessions(),
        audit: AuditPort = this.audit,
        tx: TxExecutor = this.tx,
    ) = AdminMemberApplicationService(port, commands, audit, sessions, MemberChangeLock(sessions), tx, CoroutineScope(Dispatchers.Default))

    private suspend fun status(id: String) = tx.readTx { port.find(id) }?.status

    private suspend fun actions(id: String) =
        tx.readTx { audit.find(AuditFilter(targetId = id), PageQuery.of()) }.items.map { it.actorId to it.action }

    private suspend fun refused(call: suspend () -> Unit) = assertFailsWith<DomainException> { call() }

    @Test
    fun `members are searched by text, state, role and sign-up day`() =
        runBlocking {
            jdbc.update("update users set suspended_at = now() where id = 'kim'")
            jdbc.update("update users set deleted_at = now(), suspended_at = now() where id = 'lee'")

            suspend fun ids(
                filter: MemberFilter,
                sort: Sort<MemberSort> = newest,
                page: PageQuery = PageQuery.of(),
            ) = service().search("root", filter, page, sort).items.map { it.id }
            assertEquals(listOf("lee", "kim", "other", "root"), ids(MemberFilter()))
            assertEquals(listOf("other", "kim"), ids(MemberFilter(), Sort.asc(MemberSort.CREATED_AT)).drop(1).take(2))
            assertEquals(listOf("other", "root"), ids(MemberFilter(), page = PageQuery.of(1, 2)))
            assertEquals(4, service().search("root", MemberFilter(), PageQuery.of(1, 2), newest).totalElements)
            assertEquals(listOf("kim"), ids(MemberFilter(text = SearchText.parse("KIM@EX"))))
            assertEquals(listOf("kim"), ids(MemberFilter(text = SearchText.parse("k_kim"))))
            assertEquals(emptyList(), ids(MemberFilter(text = SearchText.parse("%"))))
            assertEquals(listOf("kim"), ids(MemberFilter(status = MemberStatus.SUSPENDED)))
            assertEquals(listOf("lee"), ids(MemberFilter(status = MemberStatus.WITHDRAWN)))
            assertEquals(listOf("other", "root"), ids(MemberFilter(status = MemberStatus.ACTIVE, role = "admin")))
            assertEquals(listOf("other"), ids(MemberFilter(period = DateRange.parse("2026-12-02", "2026-12-02"))))
        }

    @Test
    fun `a suspended member is shut out and comes back`() =
        runBlocking {
            val sessions = RecordingSessions()
            val service = service(sessions)
            service.suspend("root", "kim", reason)
            service.suspend("other", "kim", reason)
            assertEquals(listOf("revoke", "end"), sessions.calls, "suspending twice changes nothing")
            assertTrue(service.isSuspended("kim"))

            val signIn = LocalSigninCommand("kim@example.com", PASSWORD)
            assertEquals(ErrorCode.FORBIDDEN, refused { users.signinLocal(signIn) }.errorCode)
            assertNull(users.signinLocal(signIn.copy(password = "wrong-$PASSWORD")), "told only after the right password")
            assertNull(users.findActive("kim"))
            val old = jdbc.queryForObject("select password_hash from users where id = 'kim'", String::class.java)!!
            assertNull(tx.tx { commands.resetPassword("kim", old, "new", Instant.now()) })

            sessions.calls.clear()
            service.unsuspend("root", "kim", reason)
            service.unsuspend("root", "kim", reason)
            assertEquals(listOf("end", "reinstate", "reinstate"), sessions.calls, "a retry repairs a failed reinstate")
            assertEquals("kim", users.signinLocal(signIn)?.userId)
            assertEquals(listOf("root" to "member.unsuspend", "root" to "member.suspend"), actions("kim"))
        }

    @Test
    fun `a provider sign-in to a suspended account is refused and links nothing`() =
        runBlocking {
            jdbc.update("update users set suspended_at = now(), email_verified_at = now() where id = 'kim'")
            val google = OAuthSigninCommand("kim@example.com", ProviderKey.GOOGLE, "g-1", null, null)
            assertEquals(ErrorCode.FORBIDDEN, refused { users.signinOAuth(google) }.errorCode)
            assertEquals(LinkOutcome.NOT_FOUND, users.linkOAuth("kim", google))
            assertEquals(0, jdbc.queryForObject("select count(*) from user_identities", Int::class.java))

            jdbc.update("update users set suspended_at = null where id = 'kim'")
            users.signinOAuth(google)
            jdbc.update("update users set suspended_at = now() where id = 'kim'")
            assertEquals(ErrorCode.FORBIDDEN, refused { users.signinOAuth(google) }.errorCode, "a linked account too")
        }

    @Test
    fun `a withdrawal by an admin is published, recorded and kept from being restored while suspended`() =
        runBlocking {
            val since = Instant.parse("2026-12-01T00:00:00Z")
            service().withdraw("root", "kim", reason)
            assertEquals(MemberStatus.WITHDRAWN, status("kim"))
            assertEquals(
                1,
                jdbc.queryForObject("select count(*) from outbox_events where event_type = 'user.member.changed'", Int::class.java),
            )
            assertEquals(ErrorCode.NOT_FOUND, refused { service().withdraw("root", "kim", reason) }.errorCode)
            assertEquals("kim", tx.readTx { queries.findDeletedUserIdByEmail("kim@example.com", since) })

            service().suspend("root", "lee", reason)
            service().withdraw("root", "lee", reason)
            assertNull(tx.readTx { queries.findDeletedUserIdByEmail("lee@example.com", since) })
            assertFalse(tx.tx { commands.restoreWithdrawn("lee", since) })
            val sessions = RecordingSessions()
            service(sessions).unsuspend("root", "lee", reason)
            assertEquals(listOf("end"), sessions.calls, "a withdrawn member stays revoked")
            assertEquals("lee", tx.readTx { queries.findDeletedUserIdByEmail("lee@example.com", since) })
        }

    @Test
    fun `an admin whose role is gone is refused whatever the token says`() =
        runBlocking {
            for (sql in listOf("role = null", "role = 'admin', suspended_at = now()", "suspended_at = null, deleted_at = now()")) {
                jdbc.update("update users set $sql where id = 'other'")
                val sessions = RecordingSessions()
                val calls =
                    listOf<suspend () -> Unit>(
                        { service().search("other", MemberFilter(), PageQuery.of(), newest) },
                        { service().get("other", "kim") },
                        { service().audit("other", AuditFilter(), PageQuery.of()) },
                        { service(sessions).suspend("other", "kim", reason) },
                        { service(sessions).unsuspend("other", "kim", reason) },
                        { service(sessions).withdraw("other", "kim", reason) },
                    )
                for (call in calls) assertEquals(ErrorCode.FORBIDDEN, refused(call).errorCode, sql)
                assertTrue(sessions.calls.isEmpty())
            }
            assertEquals(ErrorCode.CONFLICT, refused { service().suspend("root", "root", reason) }.errorCode)
            assertEquals(ErrorCode.NOT_FOUND, refused { service().get("root", "nobody") }.errorCode)
            assertFalse(service().isSuspended("nobody"))
        }

    @Test
    fun `without a record there is no change, and access comes back`() =
        runBlocking {
            val broken =
                object : AuditPort by audit {
                    override fun append(entry: AuditEntry) = error("no room")
                }
            for (act in listOf<suspend AdminMemberApplicationService.() -> Unit>(
                { suspend("root", "kim", reason) },
                { withdraw("root", "kim", reason) },
            )) {
                val sessions = RecordingSessions()
                assertFailsWith<IllegalStateException> { service(sessions, broken).act() }
                assertEquals(listOf("revoke", "reinstate"), sessions.calls)
                assertEquals(MemberStatus.ACTIVE, status("kim"))
            }
        }

    @Test
    fun `access stays revoked when the change was made and only the reply was lost`() =
        runBlocking {
            val lossy =
                object : TxExecutor by tx {
                    override suspend fun <T> tx(block: () -> T): T {
                        this@AdminMemberTest.tx.tx(block)
                        error("connection lost")
                    }
                }
            val sessions = RecordingSessions()
            assertFailsWith<IllegalStateException> { service(sessions, tx = lossy).suspend("root", "kim", reason) }
            assertEquals(listOf("revoke"), sessions.calls)
            assertEquals(MemberStatus.SUSPENDED, status("kim"))
        }

    @Test
    fun `a request dropped during the change still gets its last steps`() =
        runBlocking {
            service().suspend("root", "kim", reason)
            val committed = CompletableDeferred<Unit>()
            val goOn = CompletableDeferred<Unit>()
            val slow =
                object : TxExecutor by tx {
                    override suspend fun <T> tx(block: () -> T): T =
                        this@AdminMemberTest.tx.tx(block).also {
                            committed.complete(Unit)
                            goOn.await()
                        }
                }
            val reinstated = CompletableDeferred<Unit>()
            val sessions =
                object : SessionPort by RecordingSessions() {
                    override suspend fun reinstateAccess(memberId: String) {
                        reinstated.complete(Unit)
                    }
                }
            val request = launch { service(sessions, tx = slow).unsuspend("root", "kim", reason) }
            committed.await()
            request.cancelAndJoin()
            goOn.complete(Unit)
            withTimeout(5_000) { reinstated.await() }
        }

    @Test
    fun `a session store that does not answer stops a change before it, not after`() =
        runBlocking {
            assertEquals(
                ErrorCode.SERVICE_UNAVAILABLE,
                refused { service(RecordingSessions("revoke")).suspend("root", "kim", reason) }.errorCode,
            )
            assertEquals(MemberStatus.ACTIVE, status("kim"))
            service(RecordingSessions("end")).suspend("root", "kim", reason)
            assertEquals(MemberStatus.SUSPENDED, status("kim"))
            assertEquals(
                ErrorCode.SERVICE_UNAVAILABLE,
                refused { service(RecordingSessions("end")).unsuspend("root", "kim", reason) }.errorCode,
            )
            assertEquals(MemberStatus.SUSPENDED, status("kim"))
            service(RecordingSessions("reinstate")).unsuspend("root", "kim", reason)
            assertEquals(MemberStatus.ACTIVE, status("kim"))
        }

    @Test
    fun `two admins suspending the same member at once leave one record`() =
        runBlocking {
            listOf("root", "other").map { async { service().suspend(it, "kim", reason) } }.awaitAll()
            assertEquals(1, actions("kim").size)
        }

    private companion object {
        val PASSWORD = "long-enough-" + java.util.UUID.randomUUID()
    }
}
