package com.matoo.auth.adapter.out.redis

import com.matoo.auth.application.port.out.PendingLink
import com.matoo.auth.application.port.out.PendingLinkPort
import com.matoo.auth.domain.model.OAuthProvider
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
 * Pending links under `auth:link:<hash>`, the same key and JSON as the Rust services
 * (`{"member_id","provider","subject","email","picture"}`, provider in upper case). Redis keeps only the
 * token's SHA-256; GETDEL makes a token single-use even for two requests at once.
 */
@Component
class RedisPendingLinkAdapter(
    private val redis: ReactiveStringRedisTemplate,
    private val objectMapper: ObjectMapper,
) : PendingLinkPort {
    private val random = SecureRandom()

    override suspend fun save(link: PendingLink): String {
        val bytes = ByteArray(TOKEN_BYTES).also { random.nextBytes(it) }
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val value =
            objectMapper.writeValueAsString(
                mapOf(
                    "member_id" to link.memberId,
                    "provider" to link.provider.name,
                    "subject" to link.subject,
                    "email" to link.email,
                    "picture" to link.picture,
                ),
            )
        redis.opsForValue().set(key(token), value, TTL).awaitSingle()
        return token
    }

    override suspend fun take(token: String): PendingLink? {
        val value = redis.opsForValue().getAndDelete(key(token)).awaitSingleOrNull() ?: return null
        return runCatching { parse(objectMapper.readValue(value, FIELDS)) }.getOrNull()
    }

    /** Throws for a value this format does not describe; the caller drops it. */
    private fun parse(fields: Map<String, String?>): PendingLink =
        PendingLink(
            memberId = checkNotNull(fields["member_id"]),
            provider = OAuthProvider.valueOf(checkNotNull(fields["provider"])),
            subject = checkNotNull(fields["subject"]),
            email = checkNotNull(fields["email"]),
            picture = fields["picture"],
        )

    private fun key(token: String) = "auth:link:${RedisSessionStoreAdapter.hash(token)}"

    companion object {
        private const val TOKEN_BYTES = 32
        val TTL: Duration = Duration.ofMinutes(10)
        private val FIELDS = object : TypeReference<Map<String, String?>>() {}
    }
}
