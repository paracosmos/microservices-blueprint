package com.matoo.user.adapter.`in`.event.amqp

import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.amqp.AmqpTopology
import com.matoo.core.event.dto.EventStreams
import com.matoo.user.adapter.`in`.event.UserEventDispatcher
import com.rabbitmq.client.Channel
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.amqp.core.Message
import org.springframework.amqp.core.MessageDeliveryMode
import org.springframework.amqp.core.MessageProperties
import org.springframework.amqp.rabbit.connection.CorrelationData
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Handles board events from the group queue with manual acknowledgement, as the Rust consumer does:
 * handled events are acked; a [RejectedEventException] is rejected to the dead-letter queue; any
 * other failure (or a handler answering false) copies the event to the retry queue, which brings it
 * back after [AmqpTopology.RETRY_DELAY_MS], until [AmqpTopology.MAX_DELIVERIES] sends it to the
 * dead-letter queue too.
 */
class UserAmqpEventListener(
    private val dispatcher: UserEventDispatcher,
    private val rabbitTemplate: RabbitTemplate,
    private val retryQueue: String,
) : ChannelAwareMessageListener {
    companion object {
        private val logger = LoggerFactory.getLogger(UserAmqpEventListener::class.java)
        private const val CONFIRM_TIMEOUT_SECONDS = 10L
        private const val REQUEUE_PAUSE_MS = 1_000L

        /** Headers the broker adds on each dead-letter hop; the retry copy leaves them out. */
        private val BROKER_DEATH_HEADERS = listOf("x-death", "x-first-death-", "x-last-death-")

        /** The retry header, read as any integer type: other clients may write another width. */
        internal fun retryCount(value: Any?): Int = (value as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
    }

    // The broad catch keeps one bad event from stopping the consumer; it is retried instead.
    @Suppress("TooGenericExceptionCaught")
    override fun onMessage(
        message: Message,
        channel: Channel?,
    ) {
        val ch = checkNotNull(channel) { "manual acknowledgement needs the channel" }
        val props = message.messageProperties
        val tag = props.deliveryTag
        val deliveries = retryCount(props.headers[AmqpTopology.RETRY_COUNT_HEADER]) + 1
        val failure: Exception? =
            try {
                val handled = runBlocking { dispatcher.dispatch(mapOf(EventStreams.FIELD to String(message.body, Charsets.UTF_8))) }
                if (handled) null else IllegalStateException("handler asked for a retry")
            } catch (e: Exception) {
                e
            }
        when {
            failure == null -> {
                ch.basicAck(tag, false)
            }

            failure !is RejectedEventException && deliveries < AmqpTopology.MAX_DELIVERIES -> {
                logger.warn("Event {} will be retried (delivery {})", props.messageId, deliveries, failure)
                if (retry(message, deliveries)) {
                    ch.basicAck(tag, false)
                } else {
                    // Not copied: put it back, so it is not lost, after a pause so a broker
                    // that refuses publishes does not turn this into a busy loop.
                    Thread.sleep(REQUEUE_PAUSE_MS)
                    ch.basicNack(tag, false, true)
                }
            }

            else -> {
                logger.error("Event {} moved to the dead-letter queue (delivery {})", props.messageId, deliveries, failure)
                ch.basicReject(tag, false)
            }
        }
    }

    /** Copies the event to the retry queue and waits for the broker's confirm. */
    @Suppress("TooGenericExceptionCaught")
    private fun retry(
        message: Message,
        retries: Int,
    ): Boolean {
        val source = message.messageProperties
        val props =
            MessageProperties().apply {
                contentType = source.contentType
                messageId = source.messageId
                type = source.type
                deliveryMode = MessageDeliveryMode.PERSISTENT
                source.headers
                    .filterKeys { k -> BROKER_DEATH_HEADERS.none { k.startsWith(it) } }
                    .forEach { (k, v) -> if (v != null) setHeader(k, v) }
                setHeader(AmqpTopology.RETRY_COUNT_HEADER, retries)
            }
        val correlation = CorrelationData(UUID.randomUUID().toString())
        return try {
            rabbitTemplate.send("", retryQueue, Message(message.body, props), correlation)
            correlation.future.get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS).ack() && correlation.returned == null
        } catch (e: Exception) {
            logger.warn("Copying event {} to the retry queue failed", source.messageId, e)
            false
        }
    }
}
