package com.matoo.board.adapter.out.event.redis

import com.matoo.core.event.EventPublisher
import com.matoo.core.event.EventSerde
import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.EventDto
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.core.event.dto.EventTopic
import kotlinx.coroutines.reactor.awaitSingle
import org.slf4j.LoggerFactory
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.stereotype.Component

@RegisterReflectionForBinding(EventEnvelope::class, CommentCreatedEvent::class)
@Component("redisEventPublisher")
class RedisEventPublisher(
    private val redisTemplate: ReactiveRedisTemplate<String, String>,
) : EventPublisher {
    companion object {
        private val logger = LoggerFactory.getLogger(RedisEventPublisher::class.java)
    }

    override suspend fun publish(
        topic: EventTopic,
        data: EventDto,
    ): Boolean {
        val key = topic.value
        val json = EventSerde.serializeEnvelope(topic, data)
        return redisTemplate
            .opsForStream<String, String>()
            .add(key, mapOf("payload" to json))
            .thenReturn(true)
            // Log the cause and topic at error before swallowing a Redis error, so operations can notice it.
            .doOnError { e -> logger.error("Failed to publish event to Redis stream. topic={}", key, e) }
            .onErrorReturn(false)
            .awaitSingle()
    }
}
