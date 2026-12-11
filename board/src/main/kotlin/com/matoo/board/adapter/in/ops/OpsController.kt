package com.matoo.board.adapter.`in`.ops

import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import io.swagger.v3.oas.annotations.Hidden
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest

/**
 * Internal operations API: the reindex-search command for a process that cannot run it, such as the
 * native image. The edge never routes paths with an `internal` segment, and each call needs the job
 * token; without one the API answers 404.
 */
@Hidden
@RestController
class OpsController(
    private val searchUseCase: PostSearchUseCase,
    @Value("\${admin.job-token:}") jobToken: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val tokenDigest: ByteArray? = jobToken.takeIf { it.isNotEmpty() }?.let(::digest)

    @PostMapping("/internal/v1/posts/reindex-search")
    suspend fun reindexSearch(
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
    ): Reindexed {
        requireJobToken(authorization)
        val posts = searchUseCase.rebuild()
        log.info("search index rebuilt: posts={}", posts)
        return Reindexed(posts)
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

    data class Reindexed(
        val posts: Long,
    )

    private companion object {
        const val BEARER = "Bearer "

        fun digest(value: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    }
}
