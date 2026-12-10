package com.matoo.board.adapter.out.event.redis

import com.matoo.board.application.port.out.EventStreamPort
import kotlinx.coroutines.reactor.awaitSingle
import org.slf4j.LoggerFactory
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.stereotype.Component

@Component("redisEventPublisher")
class RedisEventPublisher(
    private val redisTemplate: ReactiveRedisTemplate<String, String>,
) : EventStreamPort {
    companion object {
        private val logger = LoggerFactory.getLogger(RedisEventPublisher::class.java)
    }

    override suspend fun publish(
        stream: String,
        envelopeJson: String,
    ): Boolean =
        redisTemplate
            .opsForStream<String, String>()
            .add(stream, mapOf("payload" to envelopeJson))
            .thenReturn(true)
            .doOnError { e -> logger.warn("Failed to publish event to Redis stream. stream={}", stream, e) }
            .onErrorReturn(false)
            .awaitSingle()
}
