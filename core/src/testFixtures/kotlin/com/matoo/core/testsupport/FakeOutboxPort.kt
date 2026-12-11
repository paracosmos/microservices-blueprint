package com.matoo.core.testsupport

import com.matoo.core.event.outbox.OutboxEvent
import com.matoo.core.event.outbox.OutboxPort
import java.time.Instant

/** In-memory outbox that records whether each append ran inside a transaction. */
class FakeOutboxPort(
    private val insideTx: () -> Boolean = { true },
) : OutboxPort {
    val events = mutableListOf<OutboxEvent>()
    val published = mutableMapOf<String, Instant>()
    var appendedInsideTx = false

    override fun append(event: OutboxEvent) {
        appendedInsideTx = insideTx()
        events += event
    }

    override fun pending(limit: Int): List<OutboxEvent> = events.filter { it.id !in published }.take(limit)

    override fun markPublished(
        ids: List<String>,
        at: Instant,
    ) {
        ids.forEach { published[it] = at }
    }

    override fun purgePublishedBefore(
        cutoff: Instant,
        limit: Int,
    ): Int {
        val old = published.filterValues { it.isBefore(cutoff) }.keys.take(limit)
        events.removeAll { it.id in old }
        old.forEach { published.remove(it) }
        return old.size
    }
}
