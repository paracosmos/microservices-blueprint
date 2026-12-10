package com.matoo.core.event

import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.UserEventTopic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * CommentCreatedEvent backward compatibility check (no Spring).
 *
 * Three nullable fields were added to the event DTO shared by board (producer) and user (consumer). When a new consumer
 * deserializes an old-schema event left in the Redis PEL (missing postAuthorId/postTitle/content), the fields must
 * be null (backward compatible), and a new-schema event must round-trip without loss.
 */
class CommentCreatedEventSerdeTest {
    @Test
    fun `legacy envelope without new fields deserializes with null fields`() {
        // An old-schema envelope without the new fields (regression case shaped like a real leftover PEL event).
        val legacyJson =
            """
            {
              "eventId": "01OLDEVENTID0000000000000",
              "occurredAt": "2024-01-01T00:00:00Z",
              "type": "comment.created",
              "version": 1,
              "data": {
                "commentId": "c-1",
                "postId": "p-1",
                "userId": "commenter-1"
              }
            }
            """.trimIndent()

        val envelope = EventSerde.deserializeEnvelope(legacyJson, CommentCreatedEvent::class.java)
        val data = envelope.data

        assertEquals("c-1", data.commentId)
        assertEquals("p-1", data.postId)
        assertEquals("commenter-1", data.userId)
        assertNull(data.postAuthorId)
        assertNull(data.postTitle)
        assertNull(data.content)
    }

    @Test
    fun `enriched event round-trips without loss`() {
        val event =
            CommentCreatedEvent(
                commentId = "c-2",
                postId = "p-2",
                userId = "commenter-2",
                postAuthorId = "author-2",
                postTitle = "Title",
                content = "Comment text",
            )

        val json = EventSerde.serializeEnvelope(UserEventTopic.COMMENT_CREATED, event)
        val data = EventSerde.deserializeEnvelope(json, CommentCreatedEvent::class.java).data

        assertEquals(event, data)
        assertEquals("author-2", data.postAuthorId)
        assertEquals("Title", data.postTitle)
        assertEquals("Comment text", data.content)
    }
}
