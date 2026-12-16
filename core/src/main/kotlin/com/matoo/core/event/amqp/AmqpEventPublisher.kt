package com.matoo.core.event.amqp

import com.matoo.core.event.EventSerde
import com.matoo.core.event.outbox.EventStreamPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.amqp.core.Message
import org.springframework.amqp.core.MessageDeliveryMode
import org.springframework.amqp.core.MessageProperties
import org.springframework.amqp.rabbit.connection.CorrelationData
import org.springframework.amqp.rabbit.core.RabbitTemplate
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * The publisher with `events.provider: rabbitmq` (the default). Publishes to the stream's topic
 * exchange with the event type as the routing key, persistent and mandatory, and waits for the
 * broker's confirm: a nack or an event no queue takes returns false and stays in the outbox.
 * Picked by the service from its `events.provider`.
 */
class AmqpEventPublisher(
    private val rabbitTemplate: RabbitTemplate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : EventStreamPort {
    companion object {
        private val logger = LoggerFactory.getLogger(AmqpEventPublisher::class.java)
        private const val CONFIRM_TIMEOUT_SECONDS = 10L
    }

    // The broad catch turns any broker failure into "retry later", as the port requires.
    @Suppress("TooGenericExceptionCaught")
    override suspend fun publish(
        stream: String,
        envelopeJson: String,
    ): Boolean =
        withContext(ioDispatcher) {
            val type = EventSerde.eventType(envelopeJson) ?: ""
            val properties =
                MessageProperties().apply {
                    contentType = MessageProperties.CONTENT_TYPE_JSON
                    deliveryMode = MessageDeliveryMode.PERSISTENT
                    messageId = EventSerde.eventId(envelopeJson)
                    this.type = type
                }
            val correlation = CorrelationData(UUID.randomUUID().toString())
            try {
                rabbitTemplate.send(stream, type, Message(envelopeJson.toByteArray(), properties), correlation)
                val confirm = correlation.future.get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                val returned = correlation.returned
                when {
                    returned != null -> {
                        logger.warn("No queue is bound to {} for {}: {}", stream, type, returned.replyText)
                        false
                    }

                    !confirm.ack() -> {
                        logger.warn("The broker did not store the event on {}: {}", stream, confirm.reason())
                        false
                    }

                    else -> {
                        true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                logger.warn("Interrupted while publishing to {}", stream, e)
                false
            } catch (e: Exception) {
                logger.warn("Failed to publish event to {}", stream, e)
                false
            }
        }
}
