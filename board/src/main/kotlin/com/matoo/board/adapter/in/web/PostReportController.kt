package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.PostReportRequest
import com.matoo.board.application.port.`in`.PostReportUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Posts", description = "Posts and comments: reads are public, writes need a signed-in member")
@RestController
@RequestMapping("/api/v1/posts")
class PostReportController(
    private val postReportUseCase: PostReportUseCase,
) {
    @Operation(
        summary = "Report a post",
        description =
            "Reports from enough members hide the post until an administrator decides. A member's first report counts; " +
                "repeating it changes nothing. 403 for the member's own post or a withdrawn member; 404 when the post " +
                "does not exist, was deleted or is hidden; 503 when the member check does not answer, or with " +
                "Retry-After while the post is busy.",
    )
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    @PostMapping("/{postId}/reports")
    suspend fun report(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @PathVariable postId: String,
        @RequestBody req: PostReportRequest,
    ): ResponseEntity<Unit> {
        val member = userId?.takeIf { it.isNotBlank() } ?: throw DomainException(ErrorCode.UNAUTHORIZED, "Sign in required")
        postReportUseCase.report(postId, member, req.reason)
        return ResponseEntity.noContent().build()
    }
}
