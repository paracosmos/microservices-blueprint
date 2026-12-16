package com.matoo.core.event.amqp

/**
 * AMQP names and queue arguments for a stream `<s>` and consumer group `<g>`, the same as the Rust
 * repository's `crates/messaging/src/amqp.rs`. A broker refuses a second declaration with other
 * arguments, so both runtimes must declare exactly these:
 *
 * - `<s>`: durable topic exchange; an event is published with its type as the routing key,
 *   persistent, mandatory and with publisher confirms.
 * - `<s>.<g>`: the group's durable queue, bound with `#`, dead-lettering to `<s>.dlx`.
 * - `<s>.<g>.retry`: holds a retried event for [RETRY_DELAY_MS], then dead-letters it back to
 *   `<s>.<g>`. The [RETRY_COUNT_HEADER] header counts the retries.
 * - `<s>.dlx` (fanout) and `<s>.dlq`: rejected events and those past [MAX_DELIVERIES].
 *
 * Queues are quorum queues on RabbitMQ; `classic` leaves out `x-queue-type` for brokers without
 * quorum queues (LavinMQ on CloudAMQP's free plan).
 */
object AmqpTopology {
    const val RETRY_COUNT_HEADER = "x-retry-count"
    const val RETRY_DELAY_MS = 60_000
    const val MAX_DELIVERIES = 5
    const val QUORUM = "quorum"
    const val CLASSIC = "classic"

    fun queue(
        stream: String,
        group: String,
    ) = "$stream.$group"

    fun retryQueue(
        stream: String,
        group: String,
    ) = "${queue(stream, group)}.retry"

    fun deadLetterExchange(stream: String) = "$stream.dlx"

    fun deadLetterQueue(stream: String) = "$stream.dlq"

    /** `x-queue-type` for [QUORUM]; nothing for [CLASSIC]. */
    fun typeArguments(queueType: String): Map<String, Any> {
        require(queueType == QUORUM || queueType == CLASSIC) { "queue type must be $QUORUM or $CLASSIC: $queueType" }
        return if (queueType == QUORUM) mapOf("x-queue-type" to QUORUM) else emptyMap()
    }

    fun groupQueueArguments(
        stream: String,
        queueType: String,
    ): Map<String, Any> = typeArguments(queueType) + ("x-dead-letter-exchange" to deadLetterExchange(stream))

    fun retryQueueArguments(
        stream: String,
        group: String,
        queueType: String,
    ): Map<String, Any> =
        typeArguments(queueType) +
            mapOf(
                // Integer, as Rust sends a signed 32-bit int: brokers compare argument types too.
                "x-message-ttl" to RETRY_DELAY_MS,
                "x-dead-letter-exchange" to "",
                "x-dead-letter-routing-key" to queue(stream, group),
            )
}
