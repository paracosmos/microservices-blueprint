package com.matoo.board.infrastructure.config

import org.springframework.boot.context.properties.ConfigurationProperties

/** Outbox relay settings; the same keys as the Rust board service. */
@ConfigurationProperties("events")
data class OutboxProperties(
    val redis: Redis = Redis(),
    /** How often the relay looks for new events. */
    val relayIntervalMs: Long = 1000,
    /** Published rows are deleted after this many days. */
    val outboxRetentionDays: Long = 7,
) {
    data class Redis(
        /** Streams are trimmed to about this many entries (XADD MAXLEN ~). */
        val streamMaxLen: Long = 10_000,
    )
}
