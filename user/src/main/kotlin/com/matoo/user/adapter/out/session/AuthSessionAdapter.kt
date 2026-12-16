package com.matoo.user.adapter.out.session

import com.matoo.auth.application.port.out.RefreshTokenPort
import com.matoo.auth.application.port.out.SignInThrottlePort
import com.matoo.auth.application.port.out.ThrottleKey
import com.matoo.core.constant.IdType
import com.matoo.core.constant.MemberRevocation
import com.matoo.user.application.port.out.SessionPort
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.data.redis.core.script.RedisScript
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.UUID

/** Refresh sessions and sign-in counts in the auth module's store, and the [MemberRevocation] keys that board and auth read. */
@Component
class AuthSessionAdapter(
    private val refreshTokenPort: RefreshTokenPort,
    private val signInThrottlePort: SignInThrottlePort,
    private val redis: ReactiveStringRedisTemplate,
    @param:Value("\${jwt.access-ttl-secs}") private val accessTtlSecs: Long,
) : SessionPort {
    override suspend fun endAll(memberId: IdType) = refreshTokenPort.revokeMember(memberId)

    override suspend fun revokeAccess(memberId: IdType) = markForAccessTtl(MemberRevocation.key(memberId))

    override suspend fun holdNewSignInMethods(memberId: IdType) = markForAccessTtl(MemberRevocation.resetHoldKey(memberId))

    override suspend fun resetSignInFailures(email: String) = signInThrottlePort.reset(ThrottleKey.SignIn(email))

    /** Sets [key] until every access token issued so far has expired. */
    private suspend fun markForAccessTtl(key: String) {
        val ttl = Duration.ofSeconds(MemberRevocation.ttlSecs(accessTtlSecs))
        redis.opsForValue().set(key, "1", ttl).awaitSingle()
    }

    override suspend fun reinstateAccess(memberId: IdType) {
        redis.delete(MemberRevocation.key(memberId)).awaitSingle()
    }

    override suspend fun lock(memberId: IdType): String? {
        val token = UUID.randomUUID().toString()
        val ttl = Duration.ofSeconds(MemberRevocation.LOCK_TTL_SECS)
        val taken = redis.opsForValue().setIfAbsent(MemberRevocation.lockKey(memberId), token, ttl).awaitSingle()
        return token.takeIf { taken }
    }

    override suspend fun unlock(
        memberId: IdType,
        token: String,
    ) {
        redis.execute(UNLOCK, listOf(MemberRevocation.lockKey(memberId)), listOf(token)).awaitFirstOrNull()
    }

    private companion object {
        /** Deletes the lock only while it still holds the caller's token. */
        val UNLOCK: RedisScript<Long> =
            RedisScript.of(
                "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end return 0",
                Long::class.java,
            )
    }
}
