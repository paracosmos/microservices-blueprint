package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.port.`in`.AdminPostUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** Administrator moderation: 401 without a token, 403 unless the token's role is admin. */
@Tag(name = "Admin posts", description = "Moderation by administrators")
@RestController
@RequestMapping("/api/v1/admin/posts")
class AdminPostController(
    private val adminPostUseCase: AdminPostUseCase,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Operation(summary = "Remove any post", description = "Admin only; its comments go with it. 404 when the post does not exist.")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @DeleteMapping("/{postId}")
    suspend fun remove(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable postId: String,
    ): ResponseEntity<Unit> {
        val adminId = admin(userId, role)
        val post = adminPostUseCase.remove(postId)
        log.info("admin removed a post: post_id={} author_id={} admin_id={}", postId, post.userId, adminId)
        return ResponseEntity.noContent().build()
    }

    // The role is the one in the token, so a revoked admin keeps it until the token expires.
    private fun admin(
        userId: String?,
        role: String?,
    ): String {
        val id = userId?.takeIf { it.isNotBlank() } ?: throw DomainException(ErrorCode.UNAUTHORIZED, "Sign in required")
        if (role != TraceConstants.ROLE_ADMIN) {
            log.warn("admin route refused: user_id={}", id)
            throw DomainException(ErrorCode.FORBIDDEN, "Admins only")
        }
        return id
    }
}
