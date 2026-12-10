package com.matoo.user.adapter.`in`.ops

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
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
    @Value("\${admin.job-token:}") jobToken: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val tokenDigest: ByteArray? = jobToken.takeIf { it.isNotEmpty() }?.let(::digest)

    @PostMapping("/internal/v1/users/purge-withdrawn")
    suspend fun purgeWithdrawn(
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
    ): Purged {
        val expected = tokenDigest ?: throw DomainException(ErrorCode.NOT_FOUND)
        val given = authorization?.removePrefix(BEARER)?.takeIf { authorization.startsWith(BEARER) }
        // Compares digests, so the time taken does not depend on how much of the token matched.
        if (given == null || !MessageDigest.isEqual(digest(given), expected)) {
            throw DomainException(ErrorCode.UNAUTHORIZED)
        }
        val purged = withdrawalUseCase.purgeWithdrawn()
        log.info("purged withdrawn members: count={}", purged)
        return Purged(purged)
    }

    data class Purged(
        val purged: Int,
    )

    private companion object {
        const val BEARER = "Bearer "

        fun digest(value: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    }
}
