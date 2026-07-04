package com.matoo.user.adapter.out.cache

import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.stereotype.Repository
import java.time.Duration

/**
 * [RecoveryCodeStorePort] Redis 구현. user 모듈이 이미 주입받아 쓰는
 * ReactiveRedisTemplate<String, String>(ReactiveStringRedisTemplate) 빈을 재사용한다.
 *
 * 키: recovery:code:{email} = 코드 SHA-256 해시(TTL), recovery:attempts:{email} = 시도 카운터(TTL 동기).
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
        val ops = redisTemplate.opsForValue()
        // 재요청은 단일 활성 코드로 덮어쓰고, 기존 시도 카운터는 초기화한다.
        redisTemplate.delete(attemptsKey(email)).awaitSingleOrNull()
        ops.set(codeKey(email), codeHash, ttl).awaitSingleOrNull()
    }

    override suspend fun find(email: String): String? = redisTemplate.opsForValue().get(codeKey(email)).awaitSingleOrNull()

    override suspend fun incrementAttempts(email: String): Long {
        val key = attemptsKey(email)
        val count = redisTemplate.opsForValue().increment(key).awaitSingleOrNull() ?: 0L
        if (count == 1L) {
            // 첫 시도에서 코드와 동일 TTL 을 건다(카운터가 코드보다 오래 남지 않도록).
            redisTemplate.expire(key, ttl).awaitSingleOrNull()
        }
        return count
    }

    override suspend fun invalidate(email: String) {
        redisTemplate.delete(codeKey(email), attemptsKey(email)).awaitSingleOrNull()
    }

    private fun codeKey(email: String) = "$CODE_KEY_PREFIX$email"

    private fun attemptsKey(email: String) = "$ATTEMPTS_KEY_PREFIX$email"

    companion object {
        private const val CODE_KEY_PREFIX = "recovery:code:"
        private const val ATTEMPTS_KEY_PREFIX = "recovery:attempts:"
    }
}
