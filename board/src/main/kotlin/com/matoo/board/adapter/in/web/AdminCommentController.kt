package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.AdminCommentResponse
import com.matoo.board.application.model.CommentFilter
import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentStatus
import com.matoo.board.application.port.`in`.AdminCommentUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.auth.AdminGuard
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.PageResponse
import com.matoo.core.support.query.SearchText
import com.matoo.core.support.query.Sort
import com.matoo.core.support.query.oneOf
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 401 without a token, 403 unless the token's role is admin or once the admin withdrew or was suspended. */
@Tag(name = "Admin comments", description = "Moderation by administrators")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/admin/comments")
class AdminCommentController(
    private val comments: AdminCommentUseCase,
) {
    @Operation(
        summary = "List any comments",
        description =
            "Deleted comments and those of hidden posts included. q is part of the comment; sorted by createdAt: " +
                "`createdAt,desc` (default) or `createdAt,asc`. from/to are inclusive UTC dates.",
    )
    @GetMapping
    @Suppress("LongParameterList") // One per query parameter.
    suspend fun list(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
        @Parameter(schema = Schema(allowableValues = ["visible", "deleted"])) @RequestParam(required = false) status: String?,
        @RequestParam(required = false) postId: String?,
        @RequestParam(required = false) authorId: String?,
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
        @RequestParam(required = false) sort: String?,
    ): PageResponse<AdminCommentResponse> {
        val adminId = AdminGuard.requireAdmin(userId, role)
        val filter =
            CommentFilter(
                status = oneOf("status", status, CommentStatus.entries.associateBy { it.value }),
                postId = postId?.ifEmpty { null },
                authorId = authorId?.ifEmpty { null },
                body = q?.ifEmpty { null }?.let(SearchText::parse),
                period = DateRange.parse(from, to),
            )
        val order = Sort.parse(sort, CommentSort.FIELDS, default = Sort.desc(CommentSort.CREATED_AT))
        return PageResponse.from(comments.search(adminId, filter, PageQuery.of(page, size), order), AdminCommentResponse::from)
    }

    @Operation(summary = "Remove any comment", description = "404 when the comment does not exist or was deleted.")
    @DeleteMapping("/{commentId}")
    suspend fun remove(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable commentId: String,
    ): ResponseEntity<Unit> {
        comments.remove(AdminGuard.requireAdmin(userId, role), commentId)
        return ResponseEntity.noContent().build()
    }
}
