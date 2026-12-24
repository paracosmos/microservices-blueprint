package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.event.EventSerde
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.core.event.outbox.OutboxEvent
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.user.application.model.shownPhoto
import com.matoo.user.contracts.MemberChangedEvent
import com.matoo.user.contracts.MemberStatus
import com.matoo.user.contracts.UserEventTopic
import com.matoo.user.contracts.UserEvents
import com.matoo.user.domain.model.provider.ProviderKey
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
    /** Raises the member's version and records its current profile; false when the member is gone. */
    fun recordChange(userId: String): Boolean {
        if (repository.bumpProfileVersion(userId) == 0) return false
        val row = checkNotNull(repository.findProfile(userId)) { "member $userId vanished in its own transaction" }
        append(
            MemberChangedEvent(
                userId = row.getId(),
                nickname = row.getNickname(),
                avatarUrl = if (row.getWithdrawn()) null else photoUrl(userId),
                status = if (row.getWithdrawn()) MemberStatus.WITHDRAWN else MemberStatus.ACTIVE,
                version = row.getVersion(),
            ),
        )
        return true
    }

    /** Runs [change] under the member's row lock and records the member when another photo is shown after it. */
    fun <T> recordingPhoto(
        userId: String,
        change: () -> T,
    ): T {
        repository.lock(userId)
        val before = photoUrl(userId)
        val result = change()
        if (photoUrl(userId) != before) recordChange(userId)
        return result
    }

    /** The address of the photo shown for the member. */
    fun photoUrl(userId: String): String? =
        shownPhoto(
            repository.findUpload(userId),
            repository.findProviderPhotos(userId).map { ProviderKey.valueOf(it.getProvider().uppercase()) to it.getUrl() },
        )?.url

    /** Records that the member is purged: no nickname or photo, one version past the last. */
    fun recordPurge(member: MemberVersion) {
        append(MemberChangedEvent(member.getId(), null, null, MemberStatus.DELETED, member.getVersion() + 1))
    }

    private fun append(event: MemberChangedEvent) {
        val envelope = EventSerde.toEnvelope(UserEventTopic.MEMBER_CHANGED, UserEvents.SOURCE, event)
        outboxPort.append(OutboxEvent(id = envelope.eventId, eventType = envelope.eventType, body = EventSerde.serialize(envelope)))
    }
}
