package com.matoo.auth.adapter.out.redis

import com.matoo.auth.application.port.out.SignInMethodHoldPort
import com.matoo.core.constant.MemberRevocation
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration

/** Reads the hold the password reset writes ([MemberRevocation.resetHoldKey]), the same key as the Rust services. */
@Component
class RedisSignInMethodHoldAdapter(
    private val redis: ReactiveStringRedisTemplate,
) : SignInMethodHoldPort {
    override suspend fun remainingSecs(memberId: String): Long? {
        // Spring answers no value for a missing key and zero for a key without a TTL.
        val left = redis.getExpire(MemberRevocation.resetHoldKey(memberId)).awaitSingleOrNull() ?: return null
        return left.plus(ALMOST_A_SECOND).seconds.coerceAtLeast(1)
    }

    private companion object {
        val ALMOST_A_SECOND: Duration = Duration.ofMillis(999)
    }
}
