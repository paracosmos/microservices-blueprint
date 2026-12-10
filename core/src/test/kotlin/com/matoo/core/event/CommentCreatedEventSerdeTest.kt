package com.matoo.core.event

import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.UserEventTopic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** CommentCreatedEvent compatibility with events already in the stream (no Spring). */
class CommentCreatedEventSerdeTest {
    private fun envelope(data: String) =
        """
        {
          "eventId": "01OLDEVENTID0000000000000",
          "occurredAt": "2024-01-01T00:00:00Z",
          "type": "comment.created",
          "version": 1,
          "data": $data
        }
        """.trimIndent()

    @Test
    fun `an event without postAuthorId reads it as null`() {
        val data =
            EventSerde
                .deserializeEnvelope(
                    envelope("""{"commentId":"c-1","postId":"p-1","userId":"commenter-1"}"""),
                    CommentCreatedEvent::class.java,
                ).data

        assertEquals("c-1", data.commentId)
        assertNull(data.postAuthorId)
    }

    @Test
    fun `an event that still carries the title and text is read without them`() {
        val data =
            EventSerde
                .deserializeEnvelope(
                    envelope(
                        """{"commentId":"c-1","postId":"p-1","userId":"u","postAuthorId":"a","postTitle":"T","content":"x"}""",
                    ),
                    CommentCreatedEvent::class.java,
                ).data

        assertEquals(CommentCreatedEvent("c-1", "p-1", "u", "a"), data)
    }

    @Test
    fun `a new event carries ids only`() {
        val json =
            EventSerde.serializeEnvelope(
                UserEventTopic.COMMENT_CREATED,
                CommentCreatedEvent(commentId = "c-2", postId = "p-2", userId = "u-2", postAuthorId = "a-2"),
            )

        assertFalse(json.contains("postTitle") || json.contains("content"))
        assertEquals(
            "a-2",
            EventSerde.deserializeEnvelope(json, CommentCreatedEvent::class.java).data.postAuthorId,
        )
    }
}
