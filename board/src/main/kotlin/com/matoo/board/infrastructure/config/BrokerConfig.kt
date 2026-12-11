package com.matoo.board.infrastructure.config

import com.matoo.board.adapter.`in`.cli.Command
import com.matoo.board.adapter.`in`.event.BoardRedisEventListener
import com.matoo.core.event.EventDispatcher
import com.matoo.core.event.EventsProperties
import com.matoo.core.event.TopicHandler
import com.matoo.core.event.amqp.AmqpConsumers
import com.matoo.core.event.dto.EventStreams
import com.matoo.core.event.outbox.EventPublishers
import com.matoo.core.event.outbox.EventStreamPort
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.event.outbox.OutboxRelayRunner
import com.matoo.core.event.outbox.OutboxRelayService
import com.matoo.core.event.outbox.jpa.OutboxJpaRepository
import com.matoo.core.event.outbox.jpa.OutboxPersistenceAdapter
import com.matoo.core.event.redis.RedisStreams
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.amqp.core.Declarables
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.rabbit.connection.ConnectionFactory
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.data.redis.stream.StreamReceiver

/**
 * board's events: what it publishes from its outbox to `board.events`, and the member events of
 * `user.events` that keep its author copy. The listener starts only with `events.provider: rabbitmq`
 * (the default), checked at run time: a native image fixes bean conditions at build time.
 */
@Configuration
class BrokerConfig(
    private val properties: EventsProperties,
) {
    private val consumed = EventStreams.USER_EVENTS
    private val group = BoardRedisEventListener.GROUP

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
            OutboxRelayService(outboxPort, eventStreamPort, txExecutor, EventStreams.BOARD_EVENTS),
            properties.relayIntervalMs,
            properties.outboxRetentionDays,
        )

    /** The exchange board publishes to, declared by RabbitAdmin on connect; user declares the queues. */
    @Bean
    fun boardEventsExchange(): TopicExchange = TopicExchange(EventStreams.BOARD_EVENTS, true, false)

    @Bean
    fun eventDispatcher(handlers: List<TopicHandler>): EventDispatcher = EventDispatcher(handlers)

    @Bean
    fun userEventsTopology(): Declarables = AmqpConsumers.topology(consumed, group, properties.amqp.queueType)

    @Bean
    fun userEventsListener(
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
            autoStartup = properties.provider == EventsProperties.RABBITMQ && Command.current() == null,
        )

    @Bean
    fun streamReceiver(factory: ReactiveRedisConnectionFactory): StreamReceiver<String, MapRecord<String, String, String>> =
        RedisStreams.receiver(factory)
}
