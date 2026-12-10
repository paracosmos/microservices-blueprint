package com.matoo.board.adapter.out.persistence.outbox

import com.matoo.board.application.model.OutboxEvent
import com.matoo.board.application.port.out.OutboxPort
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Component
import java.time.Instant

@Component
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
