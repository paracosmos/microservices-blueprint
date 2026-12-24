package com.matoo.board.adapter.`in`.event

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.model.InvalidSnapshotException
import com.matoo.board.application.port.`in`.AuthorUseCase
import com.matoo.core.event.EventSerde
import com.matoo.core.event.RejectedEventException
import com.matoo.user.contracts.MemberChangedEvent
import com.matoo.user.contracts.MemberStatus
import com.matoo.user.contracts.UserEventTopic
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemberChangedHandlerTest {
    private val applied = mutableListOf<AuthorSnapshot>()

    private val handler =
        MemberChangedHandler(
            object : AuthorUseCase {
                override suspend fun apply(snapshot: AuthorSnapshot): Boolean {
                    if (snapshot.version < 1) throw InvalidSnapshotException("version must be positive")
                    applied += snapshot
                    return true
                }
            },
        )

    private fun json(
        event: MemberChangedEvent,
        source: String = "user",
    ) = EventSerde.serializeEnvelope(UserEventTopic.MEMBER_CHANGED, source, event)

    @Test
    fun `a snapshot from user is applied`(): Unit =
        runBlocking {
            assertTrue(handler.handleJson(json(MemberChangedEvent("u-1", "kim", "https://photos.test/1", MemberStatus.ACTIVE, 3))))
            assertEquals(listOf(AuthorSnapshot("u-1", "kim", "https://photos.test/1", MemberStatus.ACTIVE, 3)), applied)
        }

    @Test
    fun `another source, a malformed body or an invalid snapshot is rejected`(): Unit =
        runBlocking {
            assertThrows<RejectedEventException> {
                handler.handleJson(json(MemberChangedEvent("u-1", "admin", null, MemberStatus.ACTIVE, 9), source = "board"))
            }
            assertThrows<RejectedEventException> { handler.handleJson("""{"eventType":"user.member.changed","payload":1}""") }
            assertThrows<RejectedEventException> {
                handler.handleJson(json(MemberChangedEvent("u-1", "kim", null, MemberStatus.ACTIVE, 0)))
            }
            assertTrue(applied.isEmpty())
        }
}
