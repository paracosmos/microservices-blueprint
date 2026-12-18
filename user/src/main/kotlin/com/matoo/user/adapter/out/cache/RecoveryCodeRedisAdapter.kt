package com.matoo.user.adapter.out.cache

import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.data.redis.core.script.RedisScript
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64

/**
 * Redis implementation of [RecoveryCodeStorePort], with the same keys as the Rust services.
 *
 * Keys hold the base64url SHA-256 of the email, never the address; the `{...}` hash tag keeps one email's keys in one
 * cluster slot: `<prefix>{h}:code` (code hash, TTL), `<prefix>{h}:attempts` (counter, at least as long as the code),
 * `<prefix>{h}:sent` (cooldown marker).
 */
class RecoveryCodeRedisAdapter(
    private val redisTemplate: ReactiveRedisTemplate<String, String>,
    private val recoveryProperties: RecoveryProperties,
    private val prefix: String,
) : RecoveryCodeStorePort {
    private val ttl: Duration = Duration.ofSeconds(recoveryProperties.ttlSeconds)

    override suspend fun issue(
        email: String,
        codeHash: String,
    ): Boolean {
        val issued =
            redisTemplate
                .execute(
                    ISSUE,
                    listOf(codeKey(email), attemptsKey(email), sentKey(email)),
                    listOf(
                        codeHash,
                        ttl.seconds.toString(),
                        recoveryProperties.cooldownSeconds.toString(),
                        recoveryProperties.maxAttempts.toString(),
                    ),
                ).next()
                .awaitSingleOrNull() ?: 0L
        return issued == 1L
    }

    override suspend fun find(email: String): String? = redisTemplate.opsForValue().get(codeKey(email)).awaitSingleOrNull()

    override suspend fun incrementAttempts(email: String): Long {
        // One script, so the counter can never be left without the code's TTL.
        return redisTemplate
            .execute(INCREMENT_WITH_TTL, listOf(attemptsKey(email)), listOf(ttl.seconds.toString()))
            .next()
            .awaitSingleOrNull() ?: 0L
    }

    override suspend fun invalidate(email: String) {
        redisTemplate.delete(codeKey(email)).awaitSingleOrNull()
    }

    override suspend fun consume(
        email: String,
        codeHash: String,
    ): Boolean =
        redisTemplate
            .execute(CONSUME, listOf(codeKey(email), attemptsKey(email)), listOf(codeHash))
            .next()
            .awaitSingleOrNull() == 1L

    override suspend fun clear(email: String) {
        redisTemplate.delete(codeKey(email), attemptsKey(email)).awaitSingleOrNull()
    }

    fun codeKey(email: String) = "$prefix{${slot(email)}}:code"

    fun attemptsKey(email: String) = "$prefix{${slot(email)}}:attempts"

    fun sentKey(email: String) = "$prefix{${slot(email)}}:sent"

    companion object {
        const val RECOVERY_PREFIX = "recovery:"
        const val RESET_PREFIX = "pwreset:"
        const val LOCAL_LINK_PREFIX = "pwlink:"

        private val ISSUE =
            RedisScript.of(
                """
                if tonumber(redis.call('GET', KEYS[2]) or '0') >= tonumber(ARGV[4]) then
                  return 0
                end
                if not redis.call('SET', KEYS[3], '1', 'NX', 'EX', ARGV[3]) then
                  return 0
                end
                redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
                if redis.call('TTL', KEYS[2]) < tonumber(ARGV[2]) then
                  redis.call('EXPIRE', KEYS[2], ARGV[2])
                end
                return 1
                """.trimIndent(),
                Long::class.java,
            )
        private val INCREMENT_WITH_TTL =
            RedisScript.of(
                "local c = redis.call('INCR', KEYS[1]) " +
                    "if redis.call('TTL', KEYS[1]) < 0 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end return c",
                Long::class.java,
            )
        private val CONSUME =
            RedisScript.of(
                """
                if redis.call('GET', KEYS[1]) == ARGV[1] then
                  redis.call('DEL', KEYS[1], KEYS[2])
                  return 1
                end
                return 0
                """.trimIndent(),
                Long::class.java,
            )

        private fun slot(email: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(email.trim().lowercase().toByteArray(Charsets.UTF_8))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }
    }
}
