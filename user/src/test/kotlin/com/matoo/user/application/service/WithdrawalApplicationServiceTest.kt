package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.withdrawal.WithdrawalProperties
import com.matoo.user.support.NoopTxExecutor
import kotlinx.coroutines.runBlocking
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
    ) : UserCommandPort,
        UserQueryPort {
        val batches = mutableListOf<Int>()

        override fun findById(id: IdType): User? = null

        override fun findByIdentity(
            provider: com.matoo.user.domain.model.provider.ProviderKey,
            providerUid: String,
        ): User? = null

        override fun findByEmail(email: String): User? = null

        override fun existsByEmail(email: String): Boolean = false

        override fun existsActiveAdmin(): Boolean = false

        override fun hasAnyUser(): Boolean = withdrawnAt.isNotEmpty()

        override fun findDeletedUserIdByEmail(
            email: String,
            since: Instant,
        ): IdType? = withdrawnAt.entries.firstOrNull { "${it.key}@example.com" == email && it.value >= since }?.key

        override fun save(data: User): User = data

        override fun deleteById(id: IdType) {
            withdrawnAt[id] = Instant.EPOCH
        }

        override fun grantAdmin(userId: IdType): Int = 0

        override fun updatePassword(
            userId: IdType,
            oldHash: String,
            newHash: String,
            changedAt: Instant?,
        ): Boolean = false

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

    private class Sessions(
        val down: Boolean = false,
    ) : SessionPort {
        val ended = mutableListOf<IdType>()
        val revoked = mutableSetOf<IdType>()

        override suspend fun endAll(memberId: IdType) {
            check(!down) { "store down" }
            ended += memberId
        }

        override suspend fun revokeAccess(memberId: IdType) {
            check(!down) { "store down" }
            revoked += memberId
        }

        override suspend fun reinstateAccess(memberId: IdType) {
            check(!down) { "store down" }
            revoked -= memberId
        }
    }

    private fun service(
        users: Users,
        sessions: Sessions = Sessions(),
    ) = WithdrawalApplicationService(
        users,
        users,
        sessions,
        NoopTxExecutor(),
        WithdrawalProperties(withdrawnMemberDays = 30),
        Clock.fixed(now, ZoneOffset.UTC),
    )

    @Test
    fun `withdrawing revokes access first and ends the sessions`() =
        runBlocking {
            val users = Users()
            val sessions = Sessions()
            service(users, sessions).withdraw("u-1")
            assertEquals(listOf("u-1"), sessions.ended)
            assertEquals(setOf("u-1"), sessions.revoked)

            val e = assertFailsWith<DomainException> { service(users, Sessions(down = true)).withdraw("u-2") }
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
            assertFalse("u-2" in users.withdrawnAt, "no withdrawal while access cannot be revoked")
        }

    @Test
    fun `a withdrawal whose database step fails reinstates access`() =
        runBlocking {
            val users =
                object : UserCommandPort by Users() {
                    override fun deleteById(id: IdType): Unit = error("database down")
                }
            val sessions = Sessions()
            val service =
                WithdrawalApplicationService(
                    users,
                    Users(),
                    sessions,
                    NoopTxExecutor(),
                    WithdrawalProperties(withdrawnMemberDays = 30),
                    Clock.fixed(now, ZoneOffset.UTC),
                )
            assertFailsWith<IllegalStateException> { service.withdraw("u-1") }
            assertTrue(sessions.revoked.isEmpty())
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

            users.withdrawnAt["down"] = now
            val e = assertFailsWith<DomainException> { service(users, Sessions(down = true)).restore("down") }
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
            assertTrue("down" in users.withdrawnAt, "no restore while sessions cannot be ended")
        }

    @Test
    fun `only members within the retention are restorable by email`() =
        runBlocking {
            val users = Users(mutableMapOf("in" to now.minus(Duration.ofDays(29)), "out" to now.minus(Duration.ofDays(31))))
            assertEquals("in", service(users).findRestorable("in@example.com"))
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
        }
}
