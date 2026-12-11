package com.matoo.board.adapter.`in`.event

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.model.InvalidSnapshotException
import com.matoo.board.application.port.`in`.AuthorUseCase
import com.matoo.core.event.EventSerde
import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.dto.MemberChangedEvent
import com.matoo.core.event.dto.MemberEventTopic
import com.matoo.core.event.dto.MemberStatus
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

                override suspend fun nicknames(userIds: Collection<String>) = emptyMap<String, String>()
            },
        )

    private fun json(
        event: MemberChangedEvent,
        source: String = "user",
    ) = EventSerde.serializeEnvelope(MemberEventTopic.MEMBER_CHANGED, source, event)

    @Test
    fun `a snapshot from user is applied`(): Unit =
        runBlocking {
            assertTrue(handler.handleJson(json(MemberChangedEvent("u-1", "kim", MemberStatus.ACTIVE, 3))))
            assertEquals(listOf(AuthorSnapshot("u-1", "kim", MemberStatus.ACTIVE, 3)), applied)
        }

    @Test
    fun `another source, a malformed body or an invalid snapshot is rejected`(): Unit =
        runBlocking {
            assertThrows<RejectedEventException> {
                handler.handleJson(json(MemberChangedEvent("u-1", "admin", MemberStatus.ACTIVE, 9), source = "board"))
            }
            assertThrows<RejectedEventException> { handler.handleJson("""{"eventType":"user.member.changed","payload":1}""") }
            assertThrows<RejectedEventException> { handler.handleJson(json(MemberChangedEvent("u-1", "kim", MemberStatus.ACTIVE, 0))) }
            assertTrue(applied.isEmpty())
        }
}
