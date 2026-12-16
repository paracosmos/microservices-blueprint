package com.matoo.auth.adapter.out.redis

import com.matoo.auth.application.port.out.RefreshTokenPort
import com.matoo.auth.application.port.out.SignInThrottlePort
import com.matoo.auth.application.port.out.ThrottleKey
import com.matoo.auth.domain.model.IssuedToken
import com.matoo.auth.domain.model.RotateResult
import com.matoo.auth.infrastructure.config.AuthProperties
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.data.redis.core.script.RedisScript
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Refresh tokens and sign-in throttling in Redis, with the same keys and scripts as the Rust
 * services, so either backend can serve a session the other started.
 *
 * A refresh token is 32 random bytes (base64url); Redis keeps only its SHA-256. Keys, all under
 * `auth:`: `rt:<hash>` (live token: `<member>|<family>`), `rt-used:<hash>` (spent token),
 * `rt-grace:<hash>` (a spent token may still rotate), `rt-family:<family>` (live hashes of one
 * sign-in), `rt-member:<member>` (the member's families), `signin-fail:<hash of email>` and
 * `pwchange-fail:<hash of member>`, `mfa-fail:<hash of member>` (attempts since the last success). The scripts build
 * key names at run time, so they need a single Redis node, not Redis Cluster.
 */
@Component
class RedisSessionStoreAdapter(
    private val redis: ReactiveStringRedisTemplate,
    private val properties: AuthProperties,
) : RefreshTokenPort,
    SignInThrottlePort {
    private val random = SecureRandom()

    override suspend fun issue(memberId: String): IssuedToken {
        val (token, hash) = newToken()
        val family = newToken().first
        run(ISSUE, emptyList(), PREFIX, hash, "$memberId|$family", family, properties.refresh.ttlSecs.toString(), memberId)
        return issued(token)
    }

    override suspend fun rotate(token: String): RotateResult {
        val (next, nextHash) = newToken()
        val reply =
            run(
                ROTATE,
                emptyList(),
                PREFIX,
                hash(token),
                nextHash,
                properties.refresh.ttlSecs.toString(),
                properties.refresh.graceSecs
                    .coerceAtLeast(1)
                    .toString(),
            )
        return when {
            reply.size == 2 && reply[0] == "ok" -> RotateResult.Rotated(reply[1], issued(next))
            reply.firstOrNull() == "reused" -> RotateResult.Reused
            else -> RotateResult.Invalid
        }
    }

    override suspend fun revoke(token: String) {
        run(REVOKE, emptyList(), PREFIX, hash(token))
    }

    override suspend fun revokeMember(memberId: String) {
        run(REVOKE_MEMBER, emptyList(), PREFIX, memberId)
    }

    override suspend fun attempt(key: ThrottleKey): Long? {
        val wait =
            run(
                ATTEMPT,
                listOf(failureKey(key)),
                properties.signIn.windowSecs.toString(),
                properties.signIn.maxFailures.toString(),
            ).single()
                .toLong()
        return wait.takeIf { it > 0 }
    }

    override suspend fun reset(key: ThrottleKey) {
        redis.delete(failureKey(key)).awaitSingle()
    }

    private fun issued(token: String) = IssuedToken(token, properties.refresh.ttlSecs)

    private fun newToken(): Pair<String, String> {
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        val token = BASE64URL.encodeToString(bytes)
        return token to hash(token)
    }

    /** Runs [script] and returns its reply as strings: a list reply item by item, a number as one item. */
    private suspend fun run(
        script: RedisScript<Any>,
        keys: List<String>,
        vararg args: String,
    ): List<String> =
        redis
            .execute(script, keys, args.toList())
            .collectList()
            .awaitSingle()
            .flatMap { item -> if (item is List<*>) item.map { it.toString() } else listOf(item.toString()) }

    companion object {
        private const val PREFIX = "auth:"
        private const val TOKEN_BYTES = 32
        private val BASE64URL = Base64.getUrlEncoder().withoutPadding()

        fun hash(value: String): String = BASE64URL.encodeToString(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))

        fun failureKey(key: ThrottleKey): String =
            when (key) {
                is ThrottleKey.SignIn -> "${PREFIX}signin-fail:${hash(key.email.trim().lowercase())}"
                is ThrottleKey.PasswordChange -> "${PREFIX}pwchange-fail:${hash(key.memberId)}"
                is ThrottleKey.Mfa -> "${PREFIX}mfa-fail:${hash(key.memberId)}"
            }

        // A list reply; Spring hands back its items or the list itself depending on the driver.
        @Suppress("UNCHECKED_CAST")
        private fun script(lua: String): RedisScript<Any> = RedisScript.of(lua, List::class.java) as RedisScript<Any>

        private val ISSUE =
            script(
                """
                local prefix, hash, value, family, ttl, member = ARGV[1], ARGV[2], ARGV[3], ARGV[4], ARGV[5], ARGV[6]
                redis.call('SET', prefix .. 'rt:' .. hash, value, 'EX', ttl)
                redis.call('SADD', prefix .. 'rt-family:' .. family, hash)
                redis.call('EXPIRE', prefix .. 'rt-family:' .. family, ttl)
                local families = prefix .. 'rt-member:' .. member
                for _, old in ipairs(redis.call('SMEMBERS', families)) do
                  if redis.call('EXISTS', prefix .. 'rt-family:' .. old) == 0 then
                    redis.call('SREM', families, old)
                  end
                end
                redis.call('SADD', families, family)
                redis.call('EXPIRE', families, ttl)
                return {'1'}
                """.trimIndent(),
            )

        private val ROTATE =
            script(
                """
                local prefix, old, new, ttl, grace = ARGV[1], ARGV[2], ARGV[3], ARGV[4], ARGV[5]
                local function family_of(value)
                  return string.sub(value, string.find(value, '|', 1, true) + 1)
                end
                local function member_of(value)
                  return string.sub(value, 1, string.find(value, '|', 1, true) - 1)
                end
                local function successor(value)
                  local family = prefix .. 'rt-family:' .. family_of(value)
                  redis.call('SET', prefix .. 'rt:' .. new, value, 'EX', ttl)
                  redis.call('SADD', family, new)
                  redis.call('EXPIRE', family, ttl)
                  local member = prefix .. 'rt-member:' .. member_of(value)
                  redis.call('SADD', member, family_of(value))
                  redis.call('EXPIRE', member, ttl)
                  return {'ok', member_of(value)}
                end

                local live = redis.call('GET', prefix .. 'rt:' .. old)
                if live then
                  local family = prefix .. 'rt-family:' .. family_of(live)
                  redis.call('DEL', prefix .. 'rt:' .. old)
                  redis.call('SREM', family, old)
                  redis.call('SET', prefix .. 'rt-used:' .. old, live, 'EX', ttl)
                  redis.call('SET', prefix .. 'rt-grace:' .. old, '1', 'EX', grace)
                  return successor(live)
                end

                local used = redis.call('GET', prefix .. 'rt-used:' .. old)
                if not used then
                  return {'invalid'}
                end
                local grace_left = redis.call('EXISTS', prefix .. 'rt-grace:' .. old) == 1
                if grace_left and redis.call('EXISTS', prefix .. 'rt-family:' .. family_of(used)) == 1 then
                  return successor(used)
                end
                if grace_left then
                  return {'invalid'}
                end
                local family = prefix .. 'rt-family:' .. family_of(used)
                for _, hash in ipairs(redis.call('SMEMBERS', family)) do
                  redis.call('DEL', prefix .. 'rt:' .. hash)
                end
                redis.call('DEL', family)
                redis.call('SREM', prefix .. 'rt-member:' .. member_of(used), family_of(used))
                return {'reused'}
                """.trimIndent(),
            )

        private val REVOKE =
            script(
                """
                local prefix, hash = ARGV[1], ARGV[2]
                local value = redis.call('GET', prefix .. 'rt:' .. hash)
                  or redis.call('GET', prefix .. 'rt-used:' .. hash)
                if not value then
                  return {'0'}
                end
                local bar = string.find(value, '|', 1, true)
                local family_id = string.sub(value, bar + 1)
                local family = prefix .. 'rt-family:' .. family_id
                for _, member in ipairs(redis.call('SMEMBERS', family)) do
                  redis.call('DEL', prefix .. 'rt:' .. member)
                end
                redis.call('DEL', family)
                redis.call('SREM', prefix .. 'rt-member:' .. string.sub(value, 1, bar - 1), family_id)
                return {'1'}
                """.trimIndent(),
            )

        private val REVOKE_MEMBER =
            script(
                """
                local prefix, member = ARGV[1], ARGV[2]
                local families = prefix .. 'rt-member:' .. member
                for _, family in ipairs(redis.call('SMEMBERS', families)) do
                  for _, hash in ipairs(redis.call('SMEMBERS', prefix .. 'rt-family:' .. family)) do
                    redis.call('DEL', prefix .. 'rt:' .. hash)
                  end
                  redis.call('DEL', prefix .. 'rt-family:' .. family)
                end
                redis.call('DEL', families)
                return {'1'}
                """.trimIndent(),
            )

        private val ATTEMPT =
            script(
                """
                local count = redis.call('INCR', KEYS[1])
                if count == 1 then
                  redis.call('EXPIRE', KEYS[1], ARGV[1])
                end
                if count > tonumber(ARGV[2]) then
                  return {tostring(math.max(redis.call('TTL', KEYS[1]), 1))}
                end
                return {'0'}
                """.trimIndent(),
            )
    }
}
