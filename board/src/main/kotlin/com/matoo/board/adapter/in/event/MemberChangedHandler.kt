package com.matoo.board.adapter.`in`.event

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.model.InvalidSnapshotException
import com.matoo.board.application.port.`in`.AuthorUseCase
import com.matoo.core.event.EventSerde
import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.TopicHandler
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.core.event.dto.MemberChangedEvent
import com.matoo.core.event.dto.MemberEventTopic
import com.matoo.core.event.dto.MemberStatus
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.stereotype.Component

/**
 * Keeps the author copy from user's member snapshots. Only user may send them, so another source is
 * rejected, as is a snapshot that can never be stored; an older or repeated one is acknowledged.
 */
@RegisterReflectionForBinding(EventEnvelope::class, MemberChangedEvent::class, MemberStatus::class)
@Component
class MemberChangedHandler(
    private val authorUseCase: AuthorUseCase,
) : TopicHandler {
    override val topic: String = MemberEventTopic.MEMBER_CHANGED.value

    override suspend fun handleJson(json: String): Boolean {
        val envelope =
            runCatching { EventSerde.deserializeEnvelope(json, MemberChangedEvent::class.java) }
                .getOrElse { throw RejectedEventException("malformed $topic event", it) }
        if (envelope.source !=
            MemberChangedEvent.SOURCE
        ) {
            throw RejectedEventException("$topic from ${envelope.source}, not ${MemberChangedEvent.SOURCE}")
        }
        val event = envelope.payload
        try {
            authorUseCase.apply(AuthorSnapshot(event.userId, event.nickname, event.status, event.version))
        } catch (e: InvalidSnapshotException) {
            throw RejectedEventException("invalid $topic event: ${e.message}", e)
        }
        return true
    }
}
