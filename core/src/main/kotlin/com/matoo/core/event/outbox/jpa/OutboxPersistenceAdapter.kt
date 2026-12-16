package com.matoo.core.event.outbox.jpa

import com.matoo.core.event.outbox.OutboxEvent
import com.matoo.core.event.outbox.OutboxPort
import org.springframework.data.domain.PageRequest
import java.time.Instant

/** The outbox table of the service's own database; register it and the entity with [OutboxJpa]. */
class OutboxPersistenceAdapter(
    private val repository: OutboxJpaRepository,
) : OutboxPort {
    override fun append(event: OutboxEvent) {
        repository.save(
            OutboxEventEntity(
                id = event.id,
                eventType = event.eventType,
                body = event.body,
                createdAt = event.createdAt,
            ),
        )
    }

    override fun pending(limit: Int): List<OutboxEvent> =
        repository.findPending(PageRequest.of(0, limit)).map {
            OutboxEvent(id = it.getId(), eventType = it.eventType, body = it.body, createdAt = it.createdAt)
        }

    override fun markPublished(
        ids: List<String>,
        at: Instant,
    ) {
        if (ids.isNotEmpty()) {
            repository.markPublished(ids, at)
        }
    }

    override fun purgePublishedBefore(
        cutoff: Instant,
        limit: Int,
    ): Int {
        val ids = repository.findPublishedBefore(cutoff, PageRequest.of(0, limit))
        return if (ids.isEmpty()) 0 else repository.deleteByIds(ids)
    }
}
