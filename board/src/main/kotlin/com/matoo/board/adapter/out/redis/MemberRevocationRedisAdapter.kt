package com.matoo.board.adapter.out.redis

import com.matoo.board.application.port.out.MemberPort
import com.matoo.core.constant.IdType
import com.matoo.core.constant.MemberRevocation
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.reactor.awaitSingle
import org.slf4j.LoggerFactory
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.stereotype.Component

/** [MemberPort] from the revocation list ([MemberRevocation]) user keeps in Redis; SERVICE_UNAVAILABLE when Redis does not answer. */
@Component
class MemberRevocationRedisAdapter(
    private val redis: ReactiveStringRedisTemplate,
) : MemberPort {
    private val logger = LoggerFactory.getLogger(javaClass)

    override suspend fun isActive(userId: IdType): Boolean =
        try {
            !redis.hasKey(MemberRevocation.key(userId)).awaitSingle()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            logger.warn("revocation list unavailable: {}", e.message)
            throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "member check unavailable", e)
        }
}
