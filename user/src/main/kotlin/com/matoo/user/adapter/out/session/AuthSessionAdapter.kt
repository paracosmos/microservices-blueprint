package com.matoo.user.adapter.out.session

import com.matoo.auth.application.port.out.RefreshTokenPort
import com.matoo.core.constant.IdType
import com.matoo.core.constant.MemberRevocation
import com.matoo.user.application.port.out.SessionPort
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration

/** Refresh sessions in the auth module's store, and the revocation list ([MemberRevocation]) that board reads. */
@Component
class AuthSessionAdapter(
    private val refreshTokenPort: RefreshTokenPort,
    private val redis: ReactiveStringRedisTemplate,
    @param:Value("\${jwt.access-ttl-secs}") private val accessTtlSecs: Long,
) : SessionPort {
    override suspend fun endAll(memberId: IdType) = refreshTokenPort.revokeMember(memberId)

    override suspend fun revokeAccess(memberId: IdType) {
        val ttl = Duration.ofSeconds(MemberRevocation.ttlSecs(accessTtlSecs))
        redis.opsForValue().set(MemberRevocation.key(memberId), "1", ttl).awaitSingle()
    }

    override suspend fun reinstateAccess(memberId: IdType) {
        redis.delete(MemberRevocation.key(memberId)).awaitSingle()
    }
}
