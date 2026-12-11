package com.matoo.core.event

import org.springframework.boot.context.properties.ConfigurationProperties

/** Broker and outbox relay settings of both services; the same keys as the Rust services. */
@ConfigurationProperties("events")
data class EventsProperties(
    /** rabbitmq (AMQP: RabbitMQ, or LavinMQ on CloudAMQP) or redis (Redis Streams). */
    val provider: String = RABBITMQ,
    val amqp: Amqp = Amqp(),
    val redis: Redis = Redis(),
    /** How often the relay looks for new events. */
    val relayIntervalMs: Long = 1000,
    /** Published rows are deleted after this many days. */
    val outboxRetentionDays: Long = 7,
) {
    companion object {
        const val RABBITMQ = "rabbitmq"
        const val REDIS = "redis"
    }

    init {
        require(provider == RABBITMQ || provider == REDIS) { "events.provider must be $RABBITMQ or $REDIS: $provider" }
    }

    data class Amqp(
        /** quorum on RabbitMQ; classic on brokers without quorum queues (LavinMQ). */
        val queueType: String = "quorum",
        /** Unacknowledged events a consumer holds at once. */
        val prefetch: Int = 16,
    )

    data class Redis(
        /** Streams are trimmed to about this many entries (XADD MAXLEN ~). */
        val streamMaxLen: Long = 10_000,
    )
}
