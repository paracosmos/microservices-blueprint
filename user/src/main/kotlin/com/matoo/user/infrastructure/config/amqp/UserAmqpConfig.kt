package com.matoo.user.infrastructure.config.amqp

import com.matoo.core.event.amqp.AmqpTopology
import com.matoo.core.event.dto.EventStreams
import com.matoo.user.adapter.`in`.cli.Command
import com.matoo.user.adapter.`in`.event.UserEventDispatcher
import com.matoo.user.adapter.`in`.event.amqp.UserAmqpEventListener
import com.matoo.user.adapter.`in`.event.redis.UserRedisRedisEventListener
import com.matoo.user.infrastructure.config.event.UserEventsProperties
import org.springframework.amqp.core.AcknowledgeMode
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.Declarables
import org.springframework.amqp.core.FanoutExchange
import org.springframework.amqp.core.Queue
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.rabbit.connection.ConnectionFactory
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.net.InetAddress
import java.util.UUID

/**
 * The board-events topology of user's consumer group and its listener. The listener starts only
 * with `events.provider: rabbitmq` (the default), checked at run time: a native image fixes bean
 * conditions at build time. RabbitAdmin declares the [Declarables] once a connection opens.
 */
@Configuration
class UserAmqpConfig(
    private val properties: UserEventsProperties,
) {
    private val stream = EventStreams.BOARD_EVENTS
    private val group = UserRedisRedisEventListener.GROUP
    private val queue = AmqpTopology.queue(stream, group)

    @Bean
    fun boardEventsTopology(): Declarables {
        val type = properties.amqp.queueType
        val exchange = TopicExchange(stream, true, false)
        val dlx = FanoutExchange(AmqpTopology.deadLetterExchange(stream), true, false)
        val dlq = Queue(AmqpTopology.deadLetterQueue(stream), true, false, false, AmqpTopology.typeArguments(type))
        val main = Queue(queue, true, false, false, AmqpTopology.groupQueueArguments(stream, type))
        val retry =
            Queue(AmqpTopology.retryQueue(stream, group), true, false, false, AmqpTopology.retryQueueArguments(stream, group, type))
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

    @Bean
    fun boardEventsListener(
        connectionFactory: ConnectionFactory,
        dispatcher: UserEventDispatcher,
        rabbitTemplate: RabbitTemplate,
    ): SimpleMessageListenerContainer =
        SimpleMessageListenerContainer(connectionFactory).apply {
            setQueueNames(queue)
            acknowledgeMode = AcknowledgeMode.MANUAL
            setPrefetchCount(properties.amqp.prefetch)
            setMessageListener(UserAmqpEventListener(dispatcher, rabbitTemplate, AmqpTopology.retryQueue(stream, group)))
            setConsumerTagStrategy { consumerName() }
            // The queue is declared on connect; a broker that is down is retried, not fatal.
            setMissingQueuesFatal(false)
            // A one-shot command must not take events.
            isAutoStartup = properties.provider == UserEventsProperties.RABBITMQ && Command.current() == null
        }

    private fun consumerName(): String =
        runCatching { "${InetAddress.getLocalHost().hostName}-${ProcessHandle.current().pid()}" }
            .getOrElse { UUID.randomUUID().toString() }
}
