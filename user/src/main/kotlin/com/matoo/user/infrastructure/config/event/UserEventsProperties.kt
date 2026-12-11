package com.matoo.user.infrastructure.config.event

import org.springframework.boot.context.properties.ConfigurationProperties

/** Broker settings; the same keys as the Rust user service. */
@ConfigurationProperties("events")
data class UserEventsProperties(
    /** rabbitmq (AMQP: RabbitMQ, or LavinMQ on CloudAMQP) or redis (Redis Streams). */
    val provider: String = "rabbitmq",
    val amqp: Amqp = Amqp(),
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
}
