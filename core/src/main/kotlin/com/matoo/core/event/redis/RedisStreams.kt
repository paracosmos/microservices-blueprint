package com.matoo.core.event.redis

import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.stream.StreamReceiver
import java.time.Duration

/** The stream receiver of [AbstractRedisEventListener]. */
object RedisStreams {
    private const val POLL_TIMEOUT_SECONDS = 30L

    fun receiver(factory: ReactiveRedisConnectionFactory): StreamReceiver<String, MapRecord<String, String, String>> =
        StreamReceiver.create(
            factory,
            StreamReceiver.StreamReceiverOptions
                .builder()
                .pollTimeout(Duration.ofSeconds(POLL_TIMEOUT_SECONDS))
                .build(),
        )
}
