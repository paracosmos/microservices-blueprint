package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.AdminPostResponse
import com.matoo.board.adapter.`in`.web.dto.AdminPostSummaryResponse
import com.matoo.board.adapter.`in`.web.dto.PostCreateRequest
import com.matoo.board.application.model.PostFilter
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostStatus
import com.matoo.board.application.port.`in`.AdminPostUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.audit.Reason
import com.matoo.core.audit.ReasonRequest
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
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 401 without a token, 403 unless the token's role is admin or once the admin withdrew or was suspended. */
@Tag(name = "Admin posts", description = "Moderation by administrators")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/admin/posts")
class AdminPostController(
    private val posts: AdminPostUseCase,
) {
    @Operation(
        summary = "List any posts",
        description =
            "Hidden and deleted posts included. q is part of the title; sorted by createdAt: `createdAt,desc` (default) " +
                "or `createdAt,asc`. from/to are inclusive UTC dates.",
    )
    @GetMapping
    @Suppress("LongParameterList") // One per query parameter.
    suspend fun list(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
        @Parameter(schema = Schema(allowableValues = ["visible", "hidden", "deleted"])) @RequestParam(required = false) status: String?,
        @RequestParam(required = false) authorId: String?,
        @Parameter(description = "Only posts with open reports", schema = Schema(allowableValues = ["true"]))
        @RequestParam(required = false)
        reported: String?,
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
        @RequestParam(required = false) sort: String?,
    ): PageResponse<AdminPostSummaryResponse> {
        val adminId = AdminGuard.requireAdmin(userId, role)
        val filter =
            PostFilter(
                status = oneOf("status", status, PostStatus.entries.associateBy { it.value }),
                authorId = authorId?.ifEmpty { null },
                reported = oneOf("reported", reported, mapOf("true" to true)) ?: false,
                title = q?.ifEmpty { null }?.let(SearchText::parse),
                period = DateRange.parse(from, to),
            )
        val order = Sort.parse(sort, PostSort.FIELDS, default = Sort.desc(PostSort.CREATED_AT))
        return PageResponse.from(posts.search(adminId, filter, PageQuery.of(page, size), order), AdminPostSummaryResponse::from)
    }

    @Operation(summary = "Read any post", description = "Hidden and deleted posts included.")
    @GetMapping("/{postId}")
    suspend fun get(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable postId: String,
    ): AdminPostResponse = AdminPostResponse.from(posts.get(AdminGuard.requireAdmin(userId, role), postId))

    @Operation(
        summary = "Edit any post",
        description = "Replaces title and content, also of a hidden post, which stays hidden. The author stays the same.",
    )
    @PutMapping("/{postId}")
    suspend fun edit(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable postId: String,
        @RequestBody req: PostCreateRequest,
    ): ResponseEntity<Unit> {
        posts.edit(AdminGuard.requireAdmin(userId, role), postId, req.title, req.content)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Hide a post",
        description =
            "Everyone else, its author included, gets 404 until it is shown again. A hidden post stays hidden. " +
                "Its open reports are settled.",
    )
    @PostMapping("/{postId}/hide")
    suspend fun hide(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable postId: String,
        @RequestBody req: ReasonRequest,
    ): ResponseEntity<Unit> {
        posts.hide(AdminGuard.requireAdmin(userId, role), postId, Reason.parse(req.reason))
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "Show a hidden post again", description = "Its open reports are settled. A visible post stays as is.")
    @PostMapping("/{postId}/unhide")
    suspend fun unhide(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable postId: String,
        @RequestBody req: ReasonRequest,
    ): ResponseEntity<Unit> {
        posts.unhide(AdminGuard.requireAdmin(userId, role), postId, Reason.parse(req.reason))
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Dismiss a post's reports",
        description =
            "Settles the open reports and shows the post again if they hid it. Without open reports nothing changes: " +
                "a post an administrator hid, or whose reporters were purged, is shown with unhide.",
    )
    @PostMapping("/{postId}/reports/dismiss")
    suspend fun dismissReports(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable postId: String,
        @RequestBody req: ReasonRequest,
    ): ResponseEntity<Unit> {
        posts.dismissReports(AdminGuard.requireAdmin(userId, role), postId, Reason.parse(req.reason))
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Remove any post",
        description =
            "Its comments go with it. 404 when the post does not exist. " +
                "403 for a withdrawn admin, 503 when the member check does not answer.",
    )
    @DeleteMapping("/{postId}")
    suspend fun remove(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable postId: String,
    ): ResponseEntity<Unit> {
        posts.remove(AdminGuard.requireAdmin(userId, role), postId)
        return ResponseEntity.noContent().build()
    }
}
