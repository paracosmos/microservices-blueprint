package com.matoo.board.adapter.out.member

import blueprint.user.v1.MemberDirectoryGrpcKt.MemberDirectoryCoroutineStub
import blueprint.user.v1.MemberDirectoryOuterClass.GetMemberRequest
import com.matoo.board.application.port.out.MemberPort
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import io.grpc.Status
import io.grpc.StatusException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit

/** Member checks against user's MemberDirectory over gRPC (blueprint.user.v1). */
@Component
class MemberGrpcAdapter(
    private val stub: MemberDirectoryCoroutineStub,
) : MemberPort {
    private val logger = LoggerFactory.getLogger(javaClass)

    override suspend fun isActive(userId: IdType): Boolean =
        try {
            stub
                .withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS)
                .getMember(GetMemberRequest.newBuilder().setUserId(userId).build())
            true
        } catch (e: StatusException) {
            if (e.status.code == Status.Code.NOT_FOUND) {
                false
            } else {
                logger.warn("user gRPC {}: {}", e.status.code, e.status.description)
                throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "member check unavailable", e)
            }
        }

    private companion object {
        /** The same limit as the Rust client (connect and call). */
        const val DEADLINE_SECONDS = 5L
    }
}
