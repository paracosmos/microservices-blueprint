package com.matoo.user.adapter.out.cache

import com.matoo.user.application.port.out.NotificationDedupPort
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.stereotype.Repository
import java.time.Duration

/** Keys notify:<key> with SET NX; the window covers outbox redelivery, which happens within seconds. */
@Repository
class NotificationDedupRedisAdapter(
    private val redisTemplate: ReactiveRedisTemplate<String, String>,
) : NotificationDedupPort {
    companion object {
        private const val KEY_PREFIX = "notify:"
        private val WINDOW: Duration = Duration.ofDays(1)
    }

    override suspend fun claim(key: String): Boolean =
        redisTemplate.opsForValue().setIfAbsent("$KEY_PREFIX$key", "1", WINDOW).awaitSingleOrNull() == true
}
