package com.matoo.board

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.model.PostFilter
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.ReasonCount
import com.matoo.board.application.port.out.AdminPostPort
import com.matoo.board.application.port.out.AuthorProfilePort
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostLikePort
import com.matoo.board.application.port.out.PostReportPort
import com.matoo.board.application.service.AuthorService
import com.matoo.board.application.service.ContentAuditService
import com.matoo.board.application.service.post.AdminPostService
import com.matoo.board.application.service.post.PostReportService
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.audit.Reason
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.ServiceUnavailableException
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.PostgresTest
import com.matoo.user.contracts.MemberStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.jdbc.core.JdbcTemplate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Reports and what they do to posts, on the migrated PostgreSQL schema. */
@PostgresTest
class PostReportTest {
    @Autowired
    lateinit var port: PostReportPort

    @Autowired
    lateinit var posts: AdminPostPort

    @Autowired
    @Qualifier("postRepositoryAdapter")
    lateinit var commands: PostCommandPort

    @Autowired
    lateinit var comments: CommentCommandPort

    @Autowired
    lateinit var profiles: AuthorProfilePort

    @Autowired
    lateinit var likes: PostLikePort

    @Autowired
    lateinit var outbox: OutboxPort

    @Autowired
    lateinit var audit: AuditPort

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val seen = Reason.parse("seen")

    private val reports get() = service(threshold = 3)

    private val admin get() = AdminPostService(posts, commands, comments, port, FakeMemberPort(), outbox, audit, tx)

    private fun service(threshold: Long) = PostReportService(port, posts, FakeMemberPort(), outbox, tx, threshold)

    @BeforeEach
    fun posts() {
        for (table in listOf("post_likes", "post_reports", "posts", "outbox_events", "member_profiles")) jdbc.execute("delete from $table")
        jdbc.execute("truncate admin_audit_log")
        for (id in listOf("p1", "p2", "p3")) {
            jdbc.update("insert into posts (id, author_id, title, content, created_at) values (?, 'kim', 't', 'c', now())", id)
        }
    }

    private suspend fun spam(
        id: String,
        vararg members: String,
    ) = members.forEach { reports.report(id, it, "spam") }

    /** Whether the post is hidden, and its open reports. */
    private suspend fun state(id: String) = admin.get("root", id).summary.let { (it.hiddenAt != null) to it.openReports }

    private fun events() = jdbc.queryForObject("select count(*) from outbox_events", Int::class.java)

    private suspend fun entries() =
        ContentAuditService(audit, FakeMemberPort(), tx)
            .list("root", AuditFilter(), PageQuery.of())
            .items
            .map { it.action to it.detail }

    private suspend fun refused(call: suspend () -> Unit) = assertFailsWith<DomainException> { call() }.errorCode

    @Test
    fun `the third member hides the post once`() =
        runBlocking {
            spam("p1", "u1", "u1", "u2")
            assertEquals(false to 2L, state("p1"))
            assertEquals(0, events())
            spam("p1", "u3")
            assertEquals(true to 3L, state("p1"))
            assertEquals(1, events())
            assertEquals(ErrorCode.NOT_FOUND, refused { spam("p1", "u4") })
            assertEquals(emptyList(), entries(), "no administrator did this")
        }

    @Test
    fun `reports that cannot count are refused`() =
        runBlocking {
            jdbc.update("update posts set deleted_at = now() where id = 'p2'")
            for ((call, code) in listOf<Pair<suspend () -> Unit, ErrorCode>>(
                suspend { reports.report("p1", "u1", "boring") } to ErrorCode.BAD_REQUEST,
                suspend { spam("p1", "kim") } to ErrorCode.FORBIDDEN,
                suspend { spam("p1", FakeMemberPort.WITHDRAWN) } to ErrorCode.FORBIDDEN,
                suspend { spam("p1", FakeMemberPort.DOWN) } to ErrorCode.SERVICE_UNAVAILABLE,
                suspend { spam("p2", "u1") } to ErrorCode.NOT_FOUND,
                suspend { spam("none", "u1") } to ErrorCode.NOT_FOUND,
                suspend { spam("p".repeat(200), "u1") } to ErrorCode.NOT_FOUND,
            )) {
                assertEquals(code, refused(call))
            }
            assertEquals(false to 0L, state("p1"))
            assertFailsWith<IllegalArgumentException> { service(threshold = 0) }
            Unit
        }

    @Test
    fun `a restored post needs three new members`() =
        runBlocking {
            for ((id, restore) in listOf<Pair<String, suspend () -> Unit>>(
                "p1" to { admin.unhide("root", "p1", seen) },
                "p2" to { admin.dismissReports("root", "p2", seen) },
            )) {
                spam(id, "u1", "u2", "u3")
                val events = events()!!
                restore()
                assertEquals(events + 1, events())
                assertEquals(false to 0L, state(id))
                spam(id, "u1", "u2", "u3", "u4", "u5")
                assertEquals(false to 2L, state(id))
                spam(id, "u6")
                assertEquals(true to 3L, state(id))
            }
        }

    @Test
    fun `keeping a post as it is settles its reports once`() =
        runBlocking {
            spam("p1", "u1", "u2", "u3")
            spam("p2", "u1")
            admin.unhide("root", "p2", seen)
            assertEquals(false to 1L, state("p2"), "showing a visible post changes nothing")
            val events = events()
            val hiddenAt = admin.get("root", "p1").summary.hiddenAt
            repeat(2) {
                admin.hide("root", "p1", seen)
                admin.dismissReports("root", "p2", seen)
            }
            assertEquals(true to 0L, state("p1"))
            assertEquals(false to 0L, state("p2"))
            assertEquals(hiddenAt, admin.get("root", "p1").summary.hiddenAt)
            assertEquals(events, events(), "everyone sees the same as before")
            assertEquals(
                setOf(
                    "post.dismiss_reports" to mapOf("reason" to "seen", "reports" to 1),
                    "post.hide" to mapOf("reason" to "seen", "reports" to 3),
                ),
                entries().toSet(),
            )
            assertEquals(2, entries().size)
        }

    @Test
    fun `dismissing late does not show what another admin hid`() =
        runBlocking {
            spam("p1", "u1")
            admin.hide("root", "p1", seen)
            admin.dismissReports("root", "p1", seen)
            assertEquals(true to 0L, state("p1"))
            assertEquals(1, entries().size)
        }

    @Test
    fun `administrators find open reports and their reasons`() =
        runBlocking {
            spam("p1", "u1")
            reports.report("p1", "u2", "abuse")
            reports.report("p1", "u3", "abuse")
            spam("p2", "u1")
            admin.dismissReports("root", "p2", seen)
            spam("p3", "u1")
            admin.remove("root", "p3")

            val found = admin.search("root", PostFilter(reported = true), PageQuery.of(), Sort.desc(PostSort.CREATED_AT))
            assertEquals(listOf("p1" to 3L), found.items.map { it.id to it.openReports })
            assertEquals(1L, found.totalElements)
            assertEquals(listOf(ReasonCount("abuse", 2), ReasonCount("spam", 1)), admin.get("root", "p1").reportReasons)
            val deleted = admin.get("root", "p3")
            assertEquals(0L to emptyList(), deleted.summary.openReports to deleted.reportReasons)
        }

    @Test
    fun `reports at once are all counted`() =
        runBlocking {
            val hiding = service(threshold = 10)
            (1..10).map { async(Dispatchers.IO) { hiding.report("p1", "u$it", "spam") } }.awaitAll()
            assertEquals(true to 10L, state("p1"))
            assertEquals(1, events())
        }

    @Test
    fun `a purged member's reports go, and the post they hid stays hidden`() =
        runBlocking {
            spam("p1", "gone", "u2", "u3")
            val authors = AuthorService(profiles, likes, port, tx)
            authors.apply(AuthorSnapshot("u2", "lee", null, MemberStatus.WITHDRAWN, 2))
            repeat(2) { authors.apply(AuthorSnapshot("gone", null, null, MemberStatus.DELETED, 3)) }
            assertEquals(true to 2L, state("p1"))
        }

    @Test
    fun `a locked post answers busy`() =
        runBlocking {
            val held = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val holder =
                async(Dispatchers.IO) {
                    tx.tx {
                        jdbc.queryForList("select id from posts where id = 'p1' for update")
                        held.complete(Unit)
                        check(release.await(WAIT_SECONDS, TimeUnit.SECONDS))
                    }
                }
            held.await()
            assertEquals(1L, assertFailsWith<ServiceUnavailableException> { spam("p1", "u1") }.retryAfterSecs)
            release.countDown()
            holder.await()
            assertEquals(false to 0L, state("p1"))
        }

    private companion object {
        const val WAIT_SECONDS = 5L
    }
}
