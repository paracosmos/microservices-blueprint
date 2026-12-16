package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.port.`in`.AdminPostUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.auth.AdminGuard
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

/** Administrator moderation: 401 without a token, 403 unless the token's role is admin or once the admin withdrew. */
@Tag(name = "Admin posts", description = "Moderation by administrators")
@RestController
@RequestMapping("/api/v1/admin/posts")
class AdminPostController(
    private val adminPostUseCase: AdminPostUseCase,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Operation(
        summary = "Remove any post",
        description =
            "Admin only; its comments go with it. 404 when the post does not exist. " +
                "403 for a withdrawn admin, 503 when the member check does not answer.",
    )
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @DeleteMapping("/{postId}")
    suspend fun remove(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable postId: String,
    ): ResponseEntity<Unit> {
        val adminId = AdminGuard.requireAdmin(userId, role)
        val authorId = adminPostUseCase.remove(postId, adminId)
        log.info("admin removed a post: post_id={} author_id={} admin_id={}", postId, authorId, adminId)
        return ResponseEntity.noContent().build()
    }
}
