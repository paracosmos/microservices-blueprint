package com.matoo.auth.adapter.out.redis

import com.matoo.auth.application.port.out.MfaChallenge
import com.matoo.auth.application.port.out.MfaStorePort
import com.matoo.auth.domain.service.Totp
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.stereotype.Component
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.ObjectMapper
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64

/**
 * Second-factor state with the Rust services' keys and JSON, all under `auth:`: `mfa-challenge:<hash>`
 * (`{"member_id","link_token"}`; Redis keeps only the token's SHA-256), `mfa-enroll:<member>` (a sealed
 * secret waiting for its first code) and `mfa-used:<member>:<step>` (SET NX: a step is accepted once).
 */
@Component
class RedisMfaStoreAdapter(
    private val redis: ReactiveStringRedisTemplate,
    private val objectMapper: ObjectMapper,
) : MfaStorePort {
    private val random = SecureRandom()

    override suspend fun saveChallenge(
        challenge: MfaChallenge,
        ttlSecs: Long,
    ): String {
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val value = objectMapper.writeValueAsString(mapOf("member_id" to challenge.memberId, "link_token" to challenge.linkToken))
        redis
            .opsForValue()
            .set(challengeKey(token), value, Duration.ofSeconds(ttlSecs.coerceAtLeast(1)))
            .awaitSingle()
        return token
    }

    override suspend fun challenge(token: String): MfaChallenge? {
        val value = redis.opsForValue().get(challengeKey(token)).awaitSingleOrNull() ?: return null
        return runCatching {
            val fields = objectMapper.readValue(value, FIELDS)
            MfaChallenge(memberId = checkNotNull(fields["member_id"]), linkToken = fields["link_token"])
        }.getOrNull()
    }

    override suspend fun endChallenge(token: String): Boolean = redis.delete(challengeKey(token)).awaitSingle() == 1L

    override suspend fun saveEnrollment(
        memberId: String,
        sealed: String,
        ttlSecs: Long,
    ) {
        redis
            .opsForValue()
            .set(enrollKey(memberId), sealed, Duration.ofSeconds(ttlSecs.coerceAtLeast(1)))
            .awaitSingle()
    }

    override suspend fun enrollment(memberId: String): String? = redis.opsForValue().get(enrollKey(memberId)).awaitSingleOrNull()

    override suspend fun endEnrollment(memberId: String) {
        redis.delete(enrollKey(memberId)).awaitSingle()
    }

    override suspend fun spendStep(
        memberId: String,
        step: Long,
    ): Boolean =
        redis
            .opsForValue()
            .setIfAbsent("auth:mfa-used:$memberId:$step", "1", Duration.ofSeconds(Totp.SPENT_STEP_SECS))
            .awaitSingle()

    private fun challengeKey(token: String) = "auth:mfa-challenge:${RedisSessionStoreAdapter.hash(token)}"

    private fun enrollKey(memberId: String) = "auth:mfa-enroll:$memberId"

    companion object {
        private const val TOKEN_BYTES = 32
        private val FIELDS = object : TypeReference<Map<String, String?>>() {}
    }
}
