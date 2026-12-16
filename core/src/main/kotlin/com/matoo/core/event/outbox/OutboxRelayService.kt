package com.matoo.core.event.outbox

import com.matoo.core.support.transaction.TxExecutor
import java.time.Duration
import java.time.Instant

/**
 * Publishes a service's outbox rows to [stream] in order, at least once: consumers deduplicate.
 *
 * Several instances may publish the same row; that is covered by consumer idempotency
 * (a row lock such as FOR UPDATE SKIP LOCKED would avoid the duplicates).
 */
class OutboxRelayService(
    private val outboxPort: OutboxPort,
    private val eventStreamPort: EventStreamPort,
    private val txExecutor: TxExecutor,
    private val stream: String,
) {
    companion object {
        const val BATCH_SIZE = 100
        const val PURGE_BATCH_SIZE = 1000
    }

    /** Publishes pending events and returns how many went out; stops at the first broker failure to keep order. */
    suspend fun relayOnce(): Int {
        val events = txExecutor.readTx { outboxPort.pending(BATCH_SIZE) }
        val sent = mutableListOf<String>()
        try {
            for (event in events) {
                if (!eventStreamPort.publish(stream, event.body)) {
                    break
                }
                sent += event.id
            }
        } finally {
            // Whatever went out is marked even if a later publish throws, so it is not sent again.
            txExecutor.tx { outboxPort.markPublished(sent, Instant.now()) }
        }
        return sent.size
    }

    /** Deletes rows published longer than [keep] ago, in batches, and returns how many went. */
    suspend fun purge(keep: Duration): Int {
        val cutoff = Instant.now().minus(keep)
        var total = 0
        do {
            val deleted = txExecutor.tx { outboxPort.purgePublishedBefore(cutoff, PURGE_BATCH_SIZE) }
            total += deleted
        } while (deleted == PURGE_BATCH_SIZE)
        return total
    }
}
