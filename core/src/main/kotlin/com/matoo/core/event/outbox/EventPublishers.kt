package com.matoo.core.event.outbox

import com.matoo.core.event.EventsProperties
import com.matoo.core.event.amqp.AmqpEventPublisher
import com.matoo.core.event.redis.RedisEventPublisher
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.data.redis.core.ReactiveRedisTemplate

/**
 * The publisher of `events.provider`, picked at run time rather than with a bean condition: a
 * native image fixes bean conditions at build time, and the provider must stay a deploy setting.
 * Neither client connects until it is used.
 */
object EventPublishers {
    fun forProvider(
        properties: EventsProperties,
        rabbitTemplate: RabbitTemplate,
        redisTemplate: ReactiveRedisTemplate<String, String>,
    ): EventStreamPort =
        when (properties.provider) {
            EventsProperties.RABBITMQ -> AmqpEventPublisher(rabbitTemplate)
            else -> RedisEventPublisher(redisTemplate, properties.redis.streamMaxLen)
        }
}
