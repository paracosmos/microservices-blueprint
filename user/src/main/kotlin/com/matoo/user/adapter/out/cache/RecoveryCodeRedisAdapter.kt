package com.matoo.user.adapter.out.cache

import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.stereotype.Repository
import java.time.Duration

/**
 * Redis implementation of [RecoveryCodeStorePort]. Reuses the ReactiveRedisTemplate<String, String>
 * (ReactiveStringRedisTemplate) bean the user module already injects.
 *
 * Keys: recovery:code:{email} = SHA-256 hash of the code (TTL), recovery:attempts:{email} = attempt counter (same TTL).
 */
@Repository
class RecoveryCodeRedisAdapter(
    private val redisTemplate: ReactiveRedisTemplate<String, String>,
    private val recoveryProperties: RecoveryProperties,
) : RecoveryCodeStorePort {
    private val ttl: Duration = Duration.ofSeconds(recoveryProperties.ttlSeconds)

    override suspend fun issue(
        email: String,
        codeHash: String,
    ) {
        // A new request overwrites the single active code; the attempt counter is left alone.
        redisTemplate.opsForValue().set(codeKey(email), codeHash, ttl).awaitSingleOrNull()
    }

    override suspend fun find(email: String): String? = redisTemplate.opsForValue().get(codeKey(email)).awaitSingleOrNull()

    override suspend fun incrementAttempts(email: String): Long {
        val key = attemptsKey(email)
        val count = redisTemplate.opsForValue().increment(key).awaitSingleOrNull() ?: 0L
        if (count == 1L) {
            // Set the code's TTL on the first attempt (so the counter never outlives the code).
            redisTemplate.expire(key, ttl).awaitSingleOrNull()
        }
        return count
    }

    override suspend fun invalidate(email: String) {
        redisTemplate.delete(codeKey(email)).awaitSingleOrNull()
    }

    override suspend fun clear(email: String) {
        redisTemplate.delete(codeKey(email), attemptsKey(email)).awaitSingleOrNull()
    }

    private fun codeKey(email: String) = "$CODE_KEY_PREFIX$email"

    private fun attemptsKey(email: String) = "$ATTEMPTS_KEY_PREFIX$email"

    companion object {
        private const val CODE_KEY_PREFIX = "recovery:code:"
        private const val ATTEMPTS_KEY_PREFIX = "recovery:attempts:"
    }
}
