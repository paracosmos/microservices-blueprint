package com.matoo.core.event.outbox

import java.time.Instant

/** An event envelope waiting in the outbox; [body] is the serialized envelope and [eventType] its stream. */
data class OutboxEvent(
    val id: String,
    val eventType: String,
    val body: String,
    val createdAt: Instant = Instant.now(),
)
