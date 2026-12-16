package com.matoo.user.infrastructure.config.amqp

import com.matoo.board.contracts.BoardEvents
import com.matoo.core.event.EventDispatcher
import com.matoo.core.event.EventsProperties
import com.matoo.core.event.TopicHandler
import com.matoo.core.event.amqp.AmqpConsumers
import com.matoo.core.event.outbox.EventPublishers
import com.matoo.core.event.outbox.EventStreamPort
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.event.outbox.OutboxRelayRunner
import com.matoo.core.event.outbox.OutboxRelayService
import com.matoo.core.event.outbox.jpa.OutboxJpaRepository
import com.matoo.core.event.outbox.jpa.OutboxPersistenceAdapter
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.adapter.`in`.cli.Command
import com.matoo.user.adapter.`in`.event.redis.UserRedisRedisEventListener
import com.matoo.user.contracts.UserEvents
import org.springframework.amqp.core.Declarables
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.rabbit.connection.ConnectionFactory
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.ReactiveRedisTemplate

/**
 * user's events: the member events it publishes from its outbox to `user.events`, and the board
 * events its consumer group takes. The listener starts only with `events.provider: rabbitmq` (the
 * default), checked at run time: a native image fixes bean conditions at build time. RabbitAdmin
 * declares the exchanges and queues once a connection opens.
 */
@Configuration
class UserAmqpConfig(
    private val properties: EventsProperties,
) {
    private val consumed = BoardEvents.STREAM
    private val group = UserRedisRedisEventListener.GROUP

    @Bean
    fun eventStreamPort(
        rabbitTemplate: RabbitTemplate,
        redisTemplate: ReactiveRedisTemplate<String, String>,
    ): EventStreamPort = EventPublishers.forProvider(properties, rabbitTemplate, redisTemplate)

    @Bean
    fun outboxPort(repository: OutboxJpaRepository): OutboxPort = OutboxPersistenceAdapter(repository)

    @Bean
    fun outboxRelayRunner(
        outboxPort: OutboxPort,
        eventStreamPort: EventStreamPort,
        txExecutor: TxExecutor,
    ): OutboxRelayRunner =
        OutboxRelayRunner(
            OutboxRelayService(outboxPort, eventStreamPort, txExecutor, UserEvents.STREAM),
            properties.relayIntervalMs,
            properties.outboxRetentionDays,
        )

    /** The exchange user publishes to; board declares its queue. */
    @Bean
    fun userEventsExchange(): TopicExchange = TopicExchange(UserEvents.STREAM, true, false)

    @Bean
    fun eventDispatcher(handlers: List<TopicHandler>): EventDispatcher = EventDispatcher(handlers)

    @Bean
    fun boardEventsTopology(): Declarables = AmqpConsumers.topology(consumed, group, properties.amqp.queueType)

    @Bean
    fun boardEventsListener(
        connectionFactory: ConnectionFactory,
        dispatcher: EventDispatcher,
        rabbitTemplate: RabbitTemplate,
    ): SimpleMessageListenerContainer =
        AmqpConsumers.listener(
            connectionFactory,
            rabbitTemplate,
            dispatcher,
            consumed,
            group,
            properties.amqp.prefetch,
            // A one-shot command must not take events.
            autoStartup = properties.provider == EventsProperties.RABBITMQ && Command.current() == null,
        )
}
