package com.matoo.user.adapter.out.cache

import com.matoo.core.constant.IdType
import com.matoo.user.application.port.out.TokenIssue
import com.matoo.user.application.port.out.VerificationTokenPort
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.data.redis.core.ReactiveRedisTemplate
import org.springframework.data.redis.core.script.RedisScript
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64

/**
 * Redis implementation of [VerificationTokenPort], with the same keys and values as the Rust services:
 * `<prefix>:token:<base64url SHA-256 of the token>` (member id), `<prefix>:sent:<member id>` (cooldown marker),
 * `<prefix>:count:<member id>:<YYYYMMDD>` and `<prefix>:total:<YYYYMMDD>` (mails issued that UTC day).
 */
class VerificationTokenRedisAdapter(
    private val redisTemplate: ReactiveRedisTemplate<String, String>,
    /** Mails a day for all members together. */
    private val dailyLimit: Long,
    private val prefix: String = PREFIX,
) : VerificationTokenPort {
    private val random = SecureRandom()

    override suspend fun issue(userId: IdType): TokenIssue = issueAt(userId, Instant.now())

    suspend fun issueAt(
        userId: IdType,
        now: Instant,
    ): TokenIssue {
        val token = base64Url(ByteArray(TOKEN_BYTES).also { random.nextBytes(it) })
        val day = DAY.format(now)
        val wait =
            redisTemplate
                .execute(
                    ISSUE,
                    listOf(tokenKey(token), "$prefix:sent:$userId", "$prefix:count:$userId:$day", "$prefix:total:$day"),
                    listOf(
                        userId,
                        TOKEN_TTL.seconds.toString(),
                        COOLDOWN.seconds.toString(),
                        COUNT_TTL.seconds.toString(),
                        MEMBER_DAILY_LIMIT.toString(),
                        dailyLimit.toString(),
                        secondsToMidnight(now).toString(),
                    ),
                ).next()
                .awaitSingle()
        return if (wait == 0L) TokenIssue.Issued(token) else TokenIssue.Wait(wait)
    }

    override suspend fun owner(token: String): IdType? = redisTemplate.opsForValue().get(tokenKey(token)).awaitSingleOrNull()

    override suspend fun drop(token: String) {
        redisTemplate.delete(tokenKey(token)).awaitSingleOrNull()
    }

    fun tokenKey(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
        return "$prefix:token:${base64Url(digest)}"
    }

    companion object {
        const val PREFIX = "emailverify"

        private const val TOKEN_BYTES = 32
        private const val MEMBER_DAILY_LIMIT = 5
        private val TOKEN_TTL: Duration = Duration.ofDays(1)
        private val COOLDOWN: Duration = Duration.ofMinutes(1)
        private val COUNT_TTL: Duration = Duration.ofDays(2)
        private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuuMMdd").withZone(ZoneOffset.UTC)

        // Returns 0 once the token is stored, or the seconds to wait; a refused request changes nothing.
        // COMPROMISE: the daily total shares no hash slot with the member's keys, so this needs a single
        // Redis node, not Redis Cluster.
        private val ISSUE =
            RedisScript.of(
                """
                local wait = math.ceil(math.max(redis.call('PTTL', KEYS[2]), 0) / 1000)
                if tonumber(redis.call('GET', KEYS[3]) or '0') >= tonumber(ARGV[5])
                  or tonumber(redis.call('GET', KEYS[4]) or '0') >= tonumber(ARGV[6]) then
                  wait = math.max(wait, tonumber(ARGV[7]))
                end
                if wait > 0 then
                  return wait
                end
                redis.call('SET', KEYS[2], '1', 'EX', ARGV[3])
                for i = 3, 4 do
                  redis.call('INCR', KEYS[i])
                  redis.call('EXPIRE', KEYS[i], ARGV[4])
                end
                redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
                return 0
                """.trimIndent(),
                Long::class.java,
            )

        fun secondsToMidnight(now: Instant): Long {
            val day = Duration.ofDays(1).seconds
            return day - now.epochSecond.mod(day)
        }

        private fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
