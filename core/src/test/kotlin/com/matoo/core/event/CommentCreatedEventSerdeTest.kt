package com.matoo.core.event

import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.UserEventTopic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * CommentCreatedEvent 하위 호환 검증(Spring 미로딩).
 *
 * board(생산)·user(소비)가 공유하는 이벤트 DTO에 nullable 필드 3종을 추가했다. Redis PEL 에 남은
 * 구 스키마 이벤트(postAuthorId/postTitle/content 결측)를 신 소비자가 역직렬화할 때 필드가 null 로
 * 채워져야 하며(하위 호환), 신 스키마 이벤트는 라운드트립이 무손실이어야 한다.
 */
class CommentCreatedEventSerdeTest {
    @Test
    fun `legacy envelope without new fields deserializes with null fields`() {
        // 신 필드가 없는 구 스키마 envelope(실제 PEL 잔여 이벤트 형태의 회귀 케이스).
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
                postTitle = "제목",
                content = "댓글 내용",
            )

        val json = EventSerde.serializeEnvelope(UserEventTopic.COMMENT_CREATED, event)
        val data = EventSerde.deserializeEnvelope(json, CommentCreatedEvent::class.java).data

        assertEquals(event, data)
        assertEquals("author-2", data.postAuthorId)
        assertEquals("제목", data.postTitle)
        assertEquals("댓글 내용", data.content)
    }
}
