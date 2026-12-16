package com.matoo.core.event.outbox

import com.matoo.core.event.outbox.OutboxEvent
import java.time.Instant

/** Outbox table: appended in the caller's transaction, drained by the relay. */
interface OutboxPort {
    fun append(event: OutboxEvent)

    /** Unpublished events, oldest first. */
    fun pending(limit: Int): List<OutboxEvent>

    fun markPublished(
        ids: List<String>,
        at: Instant,
    )

    /** Deletes up to [limit] rows published before [cutoff] and returns how many went. */
    fun purgePublishedBefore(
        cutoff: Instant,
        limit: Int,
    ): Int
}
