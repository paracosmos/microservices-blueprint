package com.matoo.board.adapter.out.event.redis

import com.matoo.board.application.port.out.EventStreamPort
import com.matoo.board.infrastructure.config.OutboxProperties
import com.matoo.core.event.dto.EventStreams
import kotlinx.coroutines.reactor.awaitSingle
import org.slf4j.LoggerFactory
import org.springframework.data.redis.connection.RedisStreamCommands.TrimOptions
import org.springframework.data.redis.connection.RedisStreamCommands.XAddOptions
import org.springframework.data.redis.connection.stream.StreamRecords
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.stereotype.Component

@Component("redisEventPublisher")
class RedisEventPublisher(
    private val redisTemplate: ReactiveRedisTemplate<String, String>,
    properties: OutboxProperties,
) : EventStreamPort {
    private val addOptions = XAddOptions.trim(TrimOptions.maxLen(properties.redis.streamMaxLen).approximate())

    companion object {
        private val logger = LoggerFactory.getLogger(RedisEventPublisher::class.java)
    }

    override suspend fun publish(
        stream: String,
        envelopeJson: String,
    ): Boolean =
        redisTemplate
            .opsForStream<String, String>()
            .add(StreamRecords.newRecord().ofMap(mapOf(EventStreams.FIELD to envelopeJson)).withStreamKey(stream), addOptions)
            .thenReturn(true)
            .doOnError { e -> logger.warn("Failed to publish event to Redis stream. stream={}", stream, e) }
            .onErrorReturn(false)
            .awaitSingle()
}
