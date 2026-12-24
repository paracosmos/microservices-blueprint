package com.matoo.board.application.service

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.model.InvalidSnapshotException
import com.matoo.board.application.port.out.AuthorProfilePort
import com.matoo.board.domain.model.ReportReason
import com.matoo.board.testsupport.FakePostLikePort
import com.matoo.board.testsupport.FakePostReportPort
import com.matoo.core.testsupport.NoopTxExecutor
import com.matoo.user.contracts.MemberStatus
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AuthorServiceTest {
    private val stored = mutableListOf<AuthorSnapshot>()

    private val likes = FakePostLikePort(visible = setOf("p1", "p2", "p3"))

    private val reports = FakePostReportPort()

    private val service =
        AuthorService(
            object : AuthorProfilePort {
                override fun apply(snapshot: AuthorSnapshot): Boolean = stored.add(snapshot)
            },
            likes,
            reports,
            NoopTxExecutor(),
        )

    @Test
    fun `inconsistent snapshots are refused before they are stored`(): Unit =
        runBlocking {
            listOf(
                AuthorSnapshot("u", null, null, MemberStatus.ACTIVE, 1),
                AuthorSnapshot("u", "kim", null, MemberStatus.DELETED, 1),
                AuthorSnapshot("u", "kim", null, MemberStatus.ACTIVE, 0),
                AuthorSnapshot("u", "a".repeat(51), null, MemberStatus.WITHDRAWN, 1),
                AuthorSnapshot("u", "kim", "u".repeat(2049), MemberStatus.ACTIVE, 1),
            ).forEach { assertThrows<InvalidSnapshotException>(it.toString()) { service.apply(it) } }
            assertTrue(stored.isEmpty())
            assertTrue(service.apply(AuthorSnapshot("u", null, null, MemberStatus.DELETED, 2)))
        }

    @Test
    fun `a purged member's likes and reports go once, also on a redelivery, and a withdrawn member keeps them`(): Unit =
        runBlocking {
            for ((post, member) in listOf("p2" to "gone", "p1" to "gone", "p1" to "stays", "p3" to "away")) {
                likes.add(post, member)
                likes.countUp(post)
                reports.add(post, member, ReportReason.SPAM)
            }

            service.apply(AuthorSnapshot("away", "lee", null, MemberStatus.WITHDRAWN, 2))
            service.apply(AuthorSnapshot("gone", null, null, MemberStatus.DELETED, 3))
            service.apply(AuthorSnapshot("gone", null, null, MemberStatus.DELETED, 3))

            assertEquals(listOf("p1" to "stays", "p3" to "away"), likes.rows.toList())
            assertEquals(setOf("p1" to "stays", "p3" to "away"), reports.rows)
            assertEquals(mapOf("p1" to 1L, "p2" to 0L, "p3" to 1L), likes.counts.toMap())
        }
}
