package com.matoo.board.application.service.post

import com.matoo.board.contracts.BoardEventTopic
import com.matoo.board.contracts.BoardEvents
import com.matoo.board.contracts.PostChangedEvent
import com.matoo.core.event.EventSerde
import com.matoo.core.event.outbox.OutboxEvent
import com.matoo.core.event.outbox.OutboxPort

/** Records that a post changed, inside the caller's transaction, so its readers (the search index) follow. */
internal fun OutboxPort.postChanged(postId: String) {
    val envelope = EventSerde.toEnvelope(BoardEventTopic.POST_CHANGED, BoardEvents.SOURCE, PostChangedEvent(postId))
    append(OutboxEvent(id = envelope.eventId, eventType = envelope.eventType, body = EventSerde.serialize(envelope)))
}
