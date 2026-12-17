package com.matoo.user.adapter.`in`.web

import com.matoo.core.audit.AuditEntryResponse
import com.matoo.core.audit.AuditFilter
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.auth.AdminGuard
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.PageResponse
import com.matoo.user.application.port.`in`.AdminMemberUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Admin members", description = "Member management by administrators")
@RestController
class AdminMemberAuditController(
    private val members: AdminMemberUseCase,
) {
    @Operation(summary = "Audit log", description = "What administrators changed about members and terms, newest first.")
    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/api/v1/admin/audit/members")
    @Suppress("LongParameterList") // One per query parameter.
    suspend fun list(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "0") size: Int,
        @RequestParam(required = false) actorId: String?,
        @RequestParam(required = false) targetId: String?,
        @RequestParam(required = false) action: String?,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
    ): PageResponse<AuditEntryResponse> {
        val admin = AdminGuard.requireAdmin(userId, role)
        val filter = AuditFilter.of(actorId, targetId, action, DateRange.parse(from, to))
        return PageResponse.from(members.audit(admin, filter, PageQuery.of(page, size)), AuditEntryResponse::from)
    }
}
