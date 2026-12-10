package com.matoo.user.adapter.`in`.grpc

import blueprint.user.v1.MemberDirectoryGrpcKt
import blueprint.user.v1.MemberDirectoryOuterClass.GetMemberRequest
import blueprint.user.v1.MemberDirectoryOuterClass.Member
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.port.`in`.UserUseCase
import io.grpc.Status
import io.grpc.StatusException
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/** Member lookups for board over gRPC (internal only); NOT_FOUND for unknown or withdrawn members. */
@Service
class MemberDirectoryGrpcService(
    private val userUseCase: UserUseCase,
) : MemberDirectoryGrpcKt.MemberDirectoryCoroutineImplBase() {
    private val logger = LoggerFactory.getLogger(javaClass)

    override suspend fun getMember(request: GetMemberRequest): Member {
        val member =
            try {
                userUseCase.me(request.userId)
            } catch (e: DomainException) {
                if (e.errorCode == ErrorCode.NOT_FOUND) throw StatusException(Status.NOT_FOUND.withDescription("member not found"))
                throw internal(e)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: RuntimeException,
            ) {
                throw internal(e)
            }
        return Member
            .newBuilder()
            .setUserId(member.id)
            .setNickname(member.nickname)
            .build()
    }

    /** Logs [cause] and hides it from the caller. */
    private fun internal(cause: Exception): StatusException {
        logger.error("member lookup failed", cause)
        return StatusException(Status.INTERNAL)
    }
}
