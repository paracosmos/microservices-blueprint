package com.matoo.core.event.amqp

import com.matoo.core.event.EventDispatcher
import org.springframework.amqp.core.AcknowledgeMode
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.Declarables
import org.springframework.amqp.core.FanoutExchange
import org.springframework.amqp.core.Queue
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.rabbit.connection.ConnectionFactory
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer
import java.net.InetAddress
import java.util.UUID

/** The consumer side of [AmqpTopology]: what a service declares and runs to take a stream's events. */
object AmqpConsumers {
    /** The exchange, group queue, retry queue and dead-letter pair of [stream] for [group]; RabbitAdmin declares them on connect. */
    fun topology(
        stream: String,
        group: String,
        queueType: String,
    ): Declarables {
        val exchange = TopicExchange(stream, true, false)
        val dlx = FanoutExchange(AmqpTopology.deadLetterExchange(stream), true, false)
        val dlq = Queue(AmqpTopology.deadLetterQueue(stream), true, false, false, AmqpTopology.typeArguments(queueType))
        val main = Queue(AmqpTopology.queue(stream, group), true, false, false, AmqpTopology.groupQueueArguments(stream, queueType))
        val retry =
            Queue(
                AmqpTopology.retryQueue(stream, group),
                true,
                false,
                false,
                AmqpTopology.retryQueueArguments(stream, group, queueType),
            )
        return Declarables(
            exchange,
            dlx,
            dlq,
            main,
            retry,
            BindingBuilder.bind(dlq).to(dlx),
            BindingBuilder.bind(main).to(exchange).with("#"),
        )
    }

    /** A listener on the group queue with manual acknowledgement; [autoStartup] false leaves it idle. */
    @Suppress("LongParameterList")
    fun listener(
        connectionFactory: ConnectionFactory,
        rabbitTemplate: RabbitTemplate,
        dispatcher: EventDispatcher,
        stream: String,
        group: String,
        prefetch: Int,
        autoStartup: Boolean,
    ): SimpleMessageListenerContainer =
        SimpleMessageListenerContainer(connectionFactory).apply {
            setQueueNames(AmqpTopology.queue(stream, group))
            acknowledgeMode = AcknowledgeMode.MANUAL
            setPrefetchCount(prefetch)
            setMessageListener(AmqpEventListener(dispatcher, rabbitTemplate, AmqpTopology.retryQueue(stream, group)))
            setConsumerTagStrategy { consumerName() }
            // The queue is declared on connect; a broker that is down is retried, not fatal.
            setMissingQueuesFatal(false)
            isAutoStartup = autoStartup
        }

    /** Host and process id, so a restarted instance is recognisable; random when the host has no name. */
    fun consumerName(): String =
        runCatching { "${InetAddress.getLocalHost().hostName}-${ProcessHandle.current().pid()}" }
            .getOrElse { UUID.randomUUID().toString() }
}
