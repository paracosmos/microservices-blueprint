package com.matoo.core.event.dto

import com.matoo.core.util.CoreUtil
import java.time.Instant

/** Wire format of every event, shared with the Rust services. [eventId] is the consumers' idempotency key. */
data class EventEnvelope<T : EventDto>(
    val eventId: String = CoreUtil.generateId(),
    val eventType: String,
    val version: Int = 1,
    val occurredAt: Instant = Instant.now(),
    val source: String,
    /** Ids, plus public state another service keeps a copy of; its type is in the publisher's contracts module. */
    val payload: T,
)
