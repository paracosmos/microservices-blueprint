package com.matoo.board.adapter.`in`.event

import com.matoo.board.application.port.`in`.PostIndexUseCase
import com.matoo.board.contracts.BoardEventTopic
import com.matoo.board.contracts.BoardEvents
import com.matoo.board.contracts.PostChangedEvent
import com.matoo.core.event.EventSerde
import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.TopicHandler

/**
 * Keeps the search index from board's own post events, reading the post's current state, so a
 * duplicate is harmless. A failure is retried. The source check is a label, not authentication: only
 * board may publish to board.events (broker permissions).
 */
class PostChangedHandler(
    private val indexUseCase: PostIndexUseCase,
) : TopicHandler {
    override val topic: String = BoardEventTopic.POST_CHANGED.value

    override suspend fun handleJson(json: String): Boolean {
        val envelope =
            runCatching { EventSerde.deserializeEnvelope(json, PostChangedEvent::class.java) }
                .getOrElse { throw RejectedEventException("malformed $topic event", it) }
        if (envelope.source != BoardEvents.SOURCE) {
            throw RejectedEventException("$topic from ${envelope.source}, not ${BoardEvents.SOURCE}")
        }
        if (envelope.payload.postId.isBlank()) throw RejectedEventException("$topic without postId")
        indexUseCase.indexPost(envelope.payload.postId)
        return true
    }
}
