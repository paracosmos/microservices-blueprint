package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.PasswordReset
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.port.`in`.AvatarUseCase
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.withdrawal.WithdrawalProperties
import com.matoo.user.support.NoopTxExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WithdrawalApplicationServiceTest {
    private val now = Instant.parse("2026-12-10T03:30:00.500Z")

    /** Members withdrawn at the given time; the purge takes the oldest first. */
    private class Users(
        val withdrawnAt: MutableMap<IdType, Instant> = mutableMapOf(),
        val deleteFails: RuntimeException? = null,
    ) : UserCommandPort,
        UserQueryPort {
        override fun lockActive(userId: IdType): Boolean = true

        override fun verifyEmail(
            userId: IdType,
            at: Instant,
        ): Boolean = error("not used")

        override fun unlinkIdentity(
            userId: IdType,
            provider: com.matoo.user.domain.model.provider.ProviderKey,
        ): Boolean = false

        val batches = mutableListOf<Int>()
        val suspended = mutableSetOf<IdType>()

        override fun findById(id: IdType): User? =
            if (id in withdrawnAt) {
                null
            } else {
                User.retrieve(id, "$id@example.com", null, id, Instant.EPOCH, emptySet(), suspended = id in suspended)
            }

        override fun findByIdentity(
            provider: com.matoo.user.domain.model.provider.ProviderKey,
            providerUid: String,
        ): User? = null

        override fun findByEmail(email: String): User? = null

        override fun existsByEmail(email: String): Boolean = false

        override fun existsActiveAdmin(): Boolean = false

        override fun hasAnyUser(): Boolean = withdrawnAt.isNotEmpty()

        override fun findRestorable(
            email: String,
            since: Instant,
        ): Restorable? =
            withdrawnAt.entries
                .firstOrNull {
                    "${it.key}@example.com" == email && it.value >= since
                }?.let { Restorable(it.key, SupportedLocale.KO) }

        override fun save(data: User): User = data

        override fun deleteById(id: IdType): Boolean {
            deleteFails?.let { throw it }
            if (id in withdrawnAt) return false
            withdrawnAt[id] = Instant.EPOCH
            return true
        }

        override fun grantAdmin(userId: IdType): Int = 0

        override fun updatePassword(
            userId: IdType,
            oldHash: String,
            newHash: String,
            changedAt: Instant?,
        ): Boolean = false

        override fun resetPassword(
            userId: IdType,
            oldHash: String,
            newHash: String,
            at: Instant,
        ): PasswordReset? = null

        override fun updateProfile(
            userId: IdType,
            nickname: String?,
            locale: SupportedLocale?,
        ): Boolean = false

        override fun republishAfter(
            after: IdType?,
            limit: Int,
        ): IdType? = null

        override fun restoreWithdrawn(
            userId: IdType,
            since: Instant,
        ): Boolean {
            val at = withdrawnAt[userId] ?: return false
            return (at >= since).also { if (it) withdrawnAt.remove(userId) }
        }

        override fun purgeWithdrawnBefore(
            cutoff: Instant,
            limit: Int,
        ): Int {
            val due =
                withdrawnAt
                    .filterValues { it < cutoff }
                    .entries
                    .sortedBy { it.value }
                    .take(limit)
            due.forEach { withdrawnAt.remove(it.key) }
            batches += due.size
            return due.size
        }
    }

    /** Records calls in order; each `*Down` flag makes that call fail. */
    private class Sessions(
        val revokeDown: Boolean = false,
        val endDown: Boolean = false,
        val reinstateDown: Boolean = false,
        val cancelOn: String? = null,
        val held: Boolean = false,
        val lockDown: Boolean = false,
        val unlockDown: Boolean = false,
        /** Each call suspends first, as a real store does. */
        val suspending: Boolean = false,
    ) : SessionPort {
        val calls = mutableListOf<String>()
        val locks = mutableListOf<String>()
        val ended = mutableListOf<IdType>()
        val revoked = mutableSetOf<IdType>()

        override suspend fun endAll(memberId: IdType) {
            if (suspending) yield()
            check(!endDown) { "store down" }
            if (cancelOn == "end") throw CancellationException("cancelled")
            calls += "end"
            ended += memberId
        }

        override suspend fun revokeAccess(memberId: IdType) {
            if (suspending) yield()
            check(!revokeDown) { "store down" }
            if (cancelOn == "revoke") throw CancellationException("cancelled")
            calls += "revoke"
            revoked += memberId
        }

        override suspend fun reinstateAccess(memberId: IdType) {
            if (suspending) yield()
            check(!reinstateDown) { "store down" }
            if (cancelOn == "reinstate") throw CancellationException("cancelled")
            calls += "reinstate"
            revoked -= memberId
        }

        override suspend fun holdNewSignInMethods(memberId: IdType) = Unit

        override suspend fun resetSignInFailures(email: String) = Unit

        override suspend fun lock(memberId: IdType): String? {
            if (suspending) yield()
            check(!lockDown) { "store down" }
            if (cancelOn == "lock") throw CancellationException("cancelled")
            if (held) return null
            locks += "lock"
            return "token"
        }

        override suspend fun unlock(
            memberId: IdType,
            token: String,
        ) {
            if (suspending) yield()
            check(!unlockDown) { "store down" }
            locks += "unlock $token"
        }
    }

    /** Runs the block as is after suspending, as the real executor does when it switches threads. */
    private class SuspendingTxExecutor : TxExecutor {
        override suspend fun <T> tx(block: () -> T): T {
            yield()
            return block()
        }

        override suspend fun <T> readTx(block: () -> T): T = tx(block)
    }

    private var sweeps = 0

    private fun service(
        users: Users,
        sessions: Sessions = Sessions(),
        tx: TxExecutor = NoopTxExecutor(),
    ) = WithdrawalApplicationService(
        users,
        users,
        sessions,
        MemberChangeLock(sessions),
        tx,
        object : AvatarUseCase {
            override suspend fun upload(
                userId: IdType,
                image: ByteArray,
            ) = error("not used")

            override suspend fun remove(userId: IdType) = error("not used")

            override suspend fun sweep() {
                sweeps++
            }
        },
        WithdrawalProperties(withdrawnMemberDays = 30),
        Clock.fixed(now, ZoneOffset.UTC),
    )

    @Test
    fun `withdrawing revokes access first, and a session store failure afterwards does not undo it`() =
        runBlocking {
            val users = Users()
            val sessions = Sessions()
            service(users, sessions).withdraw("u-1")
            assertEquals(listOf("revoke", "end"), sessions.calls)
            assertEquals(setOf("u-1"), sessions.revoked)

            val e = assertFailsWith<DomainException> { service(users, Sessions(revokeDown = true)).withdraw("u-2") }
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
            assertFalse("u-2" in users.withdrawnAt, "no withdrawal while access cannot be revoked")

            service(users, Sessions(endDown = true)).withdraw("u-3")
            assertTrue("u-3" in users.withdrawnAt)
        }

    @Test
    fun `a withdrawal whose database step fails reinstates access`() =
        runBlocking {
            val sessions = Sessions()
            assertFailsWith<IllegalStateException> {
                service(Users(deleteFails = IllegalStateException("database down")), sessions).withdraw("u-1")
            }
            assertTrue(sessions.revoked.isEmpty())

            val down = Sessions(reinstateDown = true)
            assertFailsWith<IllegalStateException> {
                service(Users(deleteFails = IllegalStateException("database down")), down).withdraw("u-3")
            }
            assertEquals(setOf("u-3"), down.revoked, "a failed reinstate leaves the entry to expire")

            val suspended = Sessions()
            val users = Users(deleteFails = IllegalStateException("database down")).apply { this.suspended += "u-5" }
            assertFailsWith<IllegalStateException> { service(users, suspended).withdraw("u-5") }
            assertEquals(setOf("u-5"), suspended.revoked, "an admin suspended the member just before")

            val refused = Sessions()
            assertFailsWith<DomainException> {
                service(Users(deleteFails = DomainException(ErrorCode.CONFLICT)), refused).withdraw("u-4")
            }
            assertEquals(setOf("u-4"), refused.revoked, "a domain refusal leaves the member revoked")
        }

    @Test
    fun `one change at a time per member, released after success or failure`() =
        runBlocking {
            val users = Users()
            val held = Sessions(held = true)
            assertEquals(ErrorCode.CONFLICT, assertFailsWith<DomainException> { service(users, held).withdraw("u-1") }.errorCode)
            users.withdrawnAt["w"] = now
            assertEquals(ErrorCode.CONFLICT, assertFailsWith<DomainException> { service(users, held).restore("w") }.errorCode)
            assertTrue(held.calls.isEmpty(), "nothing ran while another request held the lock")
            assertFalse("u-1" in users.withdrawnAt)

            val down = Sessions(lockDown = true)
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, assertFailsWith<DomainException> { service(users, down).withdraw("u-1") }.errorCode)

            val sessions = Sessions()
            service(users, sessions).withdraw("u-1")
            val failed = Sessions(revokeDown = true)
            assertFailsWith<DomainException> { service(users, failed).withdraw("u-3") }
            assertEquals(listOf("lock", "unlock token"), sessions.locks)
            assertEquals(listOf("lock", "unlock token"), failed.locks)

            val notRestorable = Sessions()
            assertFalse(service(users, notRestorable).restore("nobody"))
            assertEquals(listOf("lock", "unlock token"), notRestorable.locks)

            service(users, Sessions(unlockDown = true)).withdraw("u-4")
            assertTrue("u-4" in users.withdrawnAt, "a lock left behind expires on its own")
        }

    @Test
    fun `withdrawal and restore through stores that suspend`() =
        runBlocking {
            val users = Users()
            val sessions = Sessions(suspending = true)
            val suspending = service(users, sessions, SuspendingTxExecutor())
            suspending.withdraw("u-1")
            users.withdrawnAt["u-1"] = now
            assertTrue(suspending.restore("u-1"))
            assertFalse(suspending.restore("u-1"))
            assertTrue(sessions.revoked.isEmpty())
            assertEquals(List(3) { listOf("lock", "unlock token") }.flatten(), sessions.locks)
        }

    @Test
    fun `withdrawing again is not found and keeps the member revoked`() =
        runBlocking {
            val users = Users()
            service(users).withdraw("u-1")
            val sessions = Sessions()
            val e = assertFailsWith<DomainException> { service(users, sessions).withdraw("u-1") }
            assertEquals(ErrorCode.NOT_FOUND, e.errorCode)
            assertEquals(setOf("u-1"), sessions.revoked)
        }

    @Test
    fun `cancellation passes through every step and leaves the member revoked`() =
        runBlocking {
            for (step in listOf("lock", "revoke", "end")) {
                val cancelled = Sessions(cancelOn = step)
                assertFailsWith<CancellationException> { service(Users(), cancelled).withdraw("u-$step") }
                if (step != "lock") assertEquals(listOf("lock", "unlock token"), cancelled.locks, "released after $step")
            }
            val sessions = Sessions()
            assertFailsWith<CancellationException> {
                service(Users(deleteFails = CancellationException("cancelled")), sessions).withdraw("u-tx")
            }
            assertEquals(setOf("u-tx"), sessions.revoked, "the commit may have gone through")

            for (step in listOf("end", "reinstate")) {
                val users = Users(mutableMapOf("r" to now))
                assertFailsWith<CancellationException> { service(users, Sessions(cancelOn = step)).restore("r") }
            }
        }

    @Test
    fun `restore works within the retention only and ends old sessions first`() =
        runBlocking {
            val edge = now.minus(Duration.ofDays(30)).minusMillis(500)
            val users =
                Users(mutableMapOf("in" to edge, "out" to edge.minusSeconds(1)))
            val sessions = Sessions()
            assertTrue(service(users, sessions).restore("in"), "the cutoff second itself is still within")
            assertFalse(service(users, sessions).restore("out"))
            assertFalse(service(users, sessions).restore("in"), "already restored")
            assertEquals(listOf("in", "out", "in"), sessions.ended)

            users.withdrawnAt["again"] = now
            sessions.revoked += "again"
            assertTrue(service(users, sessions).restore("again"))
            assertTrue(sessions.revoked.isEmpty(), "restore reinstates")

            users.withdrawnAt["quiet"] = now
            assertTrue(service(users, Sessions(reinstateDown = true)).restore("quiet"), "a reinstate failure keeps the restore")

            users.withdrawnAt["down"] = now
            val e = assertFailsWith<DomainException> { service(users, Sessions(endDown = true)).restore("down") }
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
            assertTrue("down" in users.withdrawnAt, "no restore while sessions cannot be ended")
        }

    @Test
    fun `only members within the retention are restorable by email`() =
        runBlocking {
            val users = Users(mutableMapOf("in" to now.minus(Duration.ofDays(29)), "out" to now.minus(Duration.ofDays(31))))
            assertEquals("in", service(users).findRestorable("in@example.com")?.userId)
            assertEquals(null, service(users).findRestorable("out@example.com"))
        }

    @Test
    fun `the purge runs batches until one comes back short`() =
        runBlocking {
            val old = now.minus(Duration.ofDays(31))
            val users = Users()
            repeat(WithdrawalApplicationService.PURGE_BATCH + 1) { users.withdrawnAt["old-$it"] = old }
            users.withdrawnAt["recent"] = now.minus(Duration.ofDays(1))

            assertEquals(WithdrawalApplicationService.PURGE_BATCH + 1, service(users).purgeWithdrawn())
            assertEquals(listOf(WithdrawalApplicationService.PURGE_BATCH, 1), users.batches)
            assertEquals(setOf("recent"), users.withdrawnAt.keys)
            assertEquals(0, service(users).purgeWithdrawn())
            assertEquals(2, sweeps, "photos go after each purge")
        }
}
