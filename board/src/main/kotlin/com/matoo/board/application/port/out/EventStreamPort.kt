package com.matoo.board.application.port.out

/** Message broker the outbox relay publishes serialized envelopes to. */
fun interface EventStreamPort {
    /** Returns false when the broker did not take the event; the relay retries it later. */
    suspend fun publish(
        stream: String,
        envelopeJson: String,
    ): Boolean
}
