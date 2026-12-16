package com.matoo.user.adapter.`in`.ops

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.adapter.`in`.auth.TotpKeyRotation
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import io.swagger.v3.oas.annotations.Hidden
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest

/**
 * Internal operations API for schedulers outside the cluster. The edge never routes paths with an
 * `internal` segment, and each call needs the job token; without one the API answers 404.
 */
@Hidden
@RestController
class OpsController(
    private val withdrawalUseCase: WithdrawalUseCase,
    private val userUseCase: UserUseCase,
    private val rotation: TotpKeyRotation,
    @Value("\${admin.job-token:}") jobToken: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val tokenDigest: ByteArray? = jobToken.takeIf { it.isNotEmpty() }?.let(::digest)

    @PostMapping("/internal/v1/users/purge-withdrawn")
    suspend fun purgeWithdrawn(
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
    ): Purged {
        requireJobToken(authorization)
        val purged = withdrawalUseCase.purgeWithdrawn()
        log.info("purged withdrawn members: count={}", purged)
        return Purged(purged)
    }

    /** The republish-members command for a process that cannot run it, such as the native image. */
    @PostMapping("/internal/v1/users/republish-members")
    suspend fun republishMembers(
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
    ): Republished {
        requireJobToken(authorization)
        val batches = userUseCase.republishMembers()
        log.info("republished members: batches={}", batches)
        return Republished(batches)
    }

    /** The reencrypt-totp command for a process that cannot run it, such as the native image. */
    @PostMapping("/internal/v1/users/reencrypt-totp")
    suspend fun reencryptTotp(
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
    ): TotpKeyRotation.Result {
        requireJobToken(authorization)
        return rotation.reencrypt()
    }

    /** NOT_FOUND without a configured token, UNAUTHORIZED unless [authorization] carries it. */
    private fun requireJobToken(authorization: String?) {
        val expected = tokenDigest ?: throw DomainException(ErrorCode.NOT_FOUND)
        val given = authorization?.removePrefix(BEARER)?.takeIf { authorization.startsWith(BEARER) }
        // Compares digests, so the time taken does not depend on how much of the token matched.
        if (given == null || !MessageDigest.isEqual(digest(given), expected)) {
            throw DomainException(ErrorCode.UNAUTHORIZED)
        }
    }

    data class Purged(
        val purged: Int,
    )

    data class Republished(
        val batches: Int,
    )

    private companion object {
        const val BEARER = "Bearer "

        fun digest(value: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    }
}
