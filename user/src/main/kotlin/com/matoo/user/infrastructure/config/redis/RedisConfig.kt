package com.matoo.user.infrastructure.config.redis

import com.matoo.core.event.redis.RedisStreams
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory
import org.springframework.data.redis.connection.stream.MapRecord
import org.springframework.data.redis.stream.StreamReceiver

@Configuration
class RedisConfig {
    @Bean
    fun streamReceiver(factory: ReactiveRedisConnectionFactory): StreamReceiver<String, MapRecord<String, String, String>> =
        RedisStreams.receiver(factory)
}
