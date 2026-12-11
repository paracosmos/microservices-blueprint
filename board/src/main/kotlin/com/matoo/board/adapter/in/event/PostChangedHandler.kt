package com.matoo.board.adapter.`in`.event

import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.core.event.EventSerde
import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.TopicHandler
import com.matoo.core.event.dto.BoardEventTopic
import com.matoo.core.event.dto.PostChangedEvent

/**
 * Keeps the search index from board's own post events, reading the post's current state, so a
 * duplicate is harmless. A failure is retried. The source check is a label, not authentication: only
 * board may publish to board.events (broker permissions).
 */
class PostChangedHandler(
    private val searchUseCase: PostSearchUseCase,
) : TopicHandler {
    override val topic: String = BoardEventTopic.POST_CHANGED.value

    override suspend fun handleJson(json: String): Boolean {
        val envelope =
            runCatching { EventSerde.deserializeEnvelope(json, PostChangedEvent::class.java) }
                .getOrElse { throw RejectedEventException("malformed $topic event", it) }
        if (envelope.source != PostChangedEvent.SOURCE) {
            throw RejectedEventException("$topic from ${envelope.source}, not ${PostChangedEvent.SOURCE}")
        }
        if (envelope.payload.postId.isBlank()) throw RejectedEventException("$topic without postId")
        searchUseCase.indexPost(envelope.payload.postId)
        return true
    }
}
