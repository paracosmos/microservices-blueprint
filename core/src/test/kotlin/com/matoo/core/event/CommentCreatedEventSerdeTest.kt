package com.matoo.core.event

import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.UserEventTopic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** The envelope shape shared with the Rust services (no Spring). */
class CommentCreatedEventSerdeTest {
    // As the Rust board service writes it.
    private val rust =
        """
        {
          "eventId": "0193c2a4-5b6e-7c3d-8e9f-0123456789ab",
          "eventType": "board.comment.created",
          "version": 1,
          "occurredAt": "2026-12-10T00:00:00Z",
          "source": "board",
          "payload": {"postId":"p-1","commentId":"c-1","postAuthorId":"a-1","commenterId":"u-1","extra":"ignored"}
        }
        """.trimIndent()

    @Test
    fun `an event from the Rust services reads`() {
        val envelope = EventSerde.deserializeEnvelope(rust, CommentCreatedEvent::class.java)

        assertEquals(CommentCreatedEvent("p-1", "c-1", "a-1", "u-1"), envelope.payload)
        assertEquals("board", envelope.source)
        assertEquals("board.comment.created", EventSerde.eventType(rust))
    }

    @Test
    fun `a new event carries the shared field names and ids only`() {
        val json =
            EventSerde.serializeEnvelope(
                UserEventTopic.COMMENT_CREATED,
                "board",
                CommentCreatedEvent(postId = "p-2", commentId = "c-2", postAuthorId = "a-2", commenterId = "u-2"),
            )

        for (field in listOf("eventId", "eventType", "version", "occurredAt", "source", "payload", "commenterId")) {
            assert(json.contains("\"$field\"")) { "missing $field in $json" }
        }
        assertFalse(json.contains("\"type\"") || json.contains("\"data\""))
        // RFC 3339 text, as the Rust side reads it.
        assert(Regex("\"occurredAt\":\"\\d{4}-\\d{2}-\\d{2}T[^\"]+Z\"").containsMatchIn(json)) { json }
        assertEquals("board.comment.created", EventSerde.eventType(json))
    }

    @Test
    fun `text that is not an envelope has no event type`() {
        assertNull(EventSerde.eventType("not json"))
        assertNull(EventSerde.eventType("""{"type":"comment.created"}"""))
    }
}
