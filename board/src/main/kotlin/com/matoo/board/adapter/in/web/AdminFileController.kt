package com.matoo.board.adapter.`in`.web

import com.matoo.board.adapter.`in`.web.dto.AdminFileResponse
import com.matoo.board.application.model.FileFilter
import com.matoo.board.application.model.FileSort
import com.matoo.board.application.model.FileState
import com.matoo.board.application.port.`in`.AdminFileUseCase
import com.matoo.board.infrastructure.config.OpenApiConfig
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.auth.AdminGuard
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.PageResponse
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
@Tag(name = "Admin files", description = "Moderation by administrators")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/admin/files")
class AdminFileController(
    private val files: AdminFileUseCase,
) {
    @Operation(
        summary = "List uploaded files",
        description =
            "Unconfirmed and deleted files included, also while file storage is off. Sorted by createdAt: " +
                "`createdAt,desc` (default) or `createdAt,asc`. from/to are inclusive UTC dates.",
    )
    @GetMapping
    @Suppress("LongParameterList") // One per query parameter.
    suspend fun list(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
        @Parameter(schema = Schema(allowableValues = ["pending", "active", "deleted"])) @RequestParam(required = false) status: String?,
        @RequestParam(required = false) ownerId: String?,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
        @RequestParam(required = false) sort: String?,
    ): PageResponse<AdminFileResponse> {
        val adminId = AdminGuard.requireAdmin(userId, role)
        val filter =
            FileFilter(
                state = oneOf("status", status, FileState.entries.associateBy { it.value }),
                ownerId = ownerId?.ifEmpty { null },
                period = DateRange.parse(from, to),
            )
        val order = Sort.parse(sort, FileSort.FIELDS, default = Sort.desc(FileSort.CREATED_AT))
        return PageResponse.from(files.search(adminId, filter, PageQuery.of(page, size), order), AdminFileResponse::from)
    }

    @Operation(
        summary = "Remove any file",
        description =
            "Posts that show it keep a broken image. 404 when it does not exist or was deleted; 503 when file storage " +
                "is off or fails, and nothing changes then.",
    )
    @DeleteMapping("/{fileId}")
    suspend fun remove(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable fileId: String,
    ): ResponseEntity<Unit> {
        files.remove(AdminGuard.requireAdmin(userId, role), fileId)
        return ResponseEntity.noContent().build()
    }
}
