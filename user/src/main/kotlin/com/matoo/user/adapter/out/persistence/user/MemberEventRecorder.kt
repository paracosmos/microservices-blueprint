package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.event.EventSerde
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.core.event.dto.MemberChangedEvent
import com.matoo.core.event.dto.MemberEventTopic
import com.matoo.core.event.dto.MemberStatus
import com.matoo.core.event.outbox.OutboxEvent
import com.matoo.core.event.outbox.OutboxPort
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.stereotype.Component

/**
 * Writes the member's snapshot to the outbox in the caller's transaction, so every committed change
 * of a member is published and none is published that did not commit.
 */
@RegisterReflectionForBinding(EventEnvelope::class, MemberChangedEvent::class, MemberStatus::class)
@Component
class MemberEventRecorder(
    private val repository: MemberEventJpaRepository,
    private val outboxPort: OutboxPort,
) {
    companion object {
        const val SOURCE = "user"
    }

    /** Raises the member's version and records its current profile; false when the member is gone. */
    fun recordChange(userId: String): Boolean {
        if (repository.bumpProfileVersion(userId) == 0) return false
        val row = checkNotNull(repository.findProfile(userId)) { "member $userId vanished in its own transaction" }
        append(
            MemberChangedEvent(
                userId = row.getId(),
                nickname = row.getNickname(),
                status = if (row.getWithdrawn()) MemberStatus.WITHDRAWN else MemberStatus.ACTIVE,
                version = row.getVersion(),
            ),
        )
        return true
    }

    /** Records that the member is purged: no nickname, one version past the last. */
    fun recordPurge(member: MemberVersion) {
        append(MemberChangedEvent(member.getId(), null, MemberStatus.DELETED, member.getVersion() + 1))
    }

    private fun append(event: MemberChangedEvent) {
        val envelope = EventSerde.toEnvelope(MemberEventTopic.MEMBER_CHANGED, SOURCE, event)
        outboxPort.append(OutboxEvent(id = envelope.eventId, eventType = envelope.eventType, body = EventSerde.serialize(envelope)))
    }
}
