package com.matoo.board.application.service

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.model.InvalidSnapshotException
import com.matoo.board.application.port.out.AuthorProfilePort
import com.matoo.core.event.dto.MemberStatus
import com.matoo.core.testsupport.NoopTxExecutor
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertTrue

class AuthorServiceTest {
    private val stored = mutableListOf<AuthorSnapshot>()

    private val service =
        AuthorService(
            object : AuthorProfilePort {
                override fun apply(snapshot: AuthorSnapshot): Boolean = stored.add(snapshot)
            },
            NoopTxExecutor(),
        )

    @Test
    fun `inconsistent snapshots are refused before they are stored`(): Unit =
        runBlocking {
            listOf(
                AuthorSnapshot("u", null, MemberStatus.ACTIVE, 1),
                AuthorSnapshot("u", "kim", MemberStatus.DELETED, 1),
                AuthorSnapshot("u", "kim", MemberStatus.ACTIVE, 0),
                AuthorSnapshot("u", "a".repeat(51), MemberStatus.WITHDRAWN, 1),
            ).forEach { assertThrows<InvalidSnapshotException>(it.toString()) { service.apply(it) } }
            assertTrue(stored.isEmpty())
            assertTrue(service.apply(AuthorSnapshot("u", null, MemberStatus.DELETED, 2)))
        }
}
