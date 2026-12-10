package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserCommandPort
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
    ) : UserCommandPort {
        val batches = mutableListOf<Int>()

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

        override suspend fun endAll(memberId: IdType) {
            check(!down) { "store down" }
            ended += memberId
        }
    }

    private fun service(
        users: Users,
        sessions: Sessions = Sessions(),
    ) = WithdrawalApplicationService(
        users,
        sessions,
        NoopTxExecutor(),
        WithdrawalProperties(withdrawnMemberDays = 30),
        Clock.fixed(now, ZoneOffset.UTC),
    )

    @Test
    fun `withdrawing ends the sessions and a store failure does not undo it`() =
        runBlocking {
            val users = Users()
            val sessions = Sessions()
            service(users, sessions).withdraw("u-1")
            assertEquals(listOf("u-1"), sessions.ended)

            service(users, Sessions(down = true)).withdraw("u-2")
            assertTrue("u-2" in users.withdrawnAt)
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

            users.withdrawnAt["down"] = now
            assertFailsWith<IllegalStateException> { service(users, Sessions(down = true)).restore("down") }
            assertTrue("down" in users.withdrawnAt, "no restore while sessions cannot be ended")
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
