package com.matoo.board.infrastructure.config

import com.matoo.board.adapter.out.event.amqp.AmqpEventPublisher
import com.matoo.board.adapter.out.event.redis.RedisEventPublisher
import com.matoo.board.application.port.out.EventStreamPort
import com.matoo.core.event.dto.EventStreams
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.ReactiveRedisTemplate

/**
 * The publisher of `events.provider`, picked at run time rather than with a bean condition: a
 * native image fixes bean conditions at build time, and the provider must stay a deploy setting.
 * Neither client connects until it is used.
 */
@Configuration
class BrokerConfig {
    @Bean
    fun eventStreamPort(
        properties: OutboxProperties,
        rabbitTemplate: RabbitTemplate,
        redisTemplate: ReactiveRedisTemplate<String, String>,
    ): EventStreamPort =
        when (properties.provider) {
            "rabbitmq" -> AmqpEventPublisher(rabbitTemplate)
            "redis" -> RedisEventPublisher(redisTemplate, properties)
            else -> error("events.provider must be rabbitmq or redis: ${properties.provider}")
        }

    /** The exchange board publishes to, declared by RabbitAdmin on connect; user declares the queues. */
    @Bean
    fun boardEventsExchange(): TopicExchange = TopicExchange(EventStreams.BOARD_EVENTS, true, false)
}
