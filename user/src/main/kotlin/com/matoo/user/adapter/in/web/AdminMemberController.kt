package com.matoo.user.adapter.`in`.web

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
import com.matoo.user.adapter.`in`.web.dto.AdminMemberResponse
import com.matoo.user.adapter.`in`.web.dto.MemberSearchRequest
import com.matoo.user.application.model.MemberFilter
import com.matoo.user.application.model.MemberSort
import com.matoo.user.application.model.MemberStatus
import com.matoo.user.application.port.`in`.AdminMemberUseCase
import com.matoo.user.domain.model.user.AdminAccount
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Admin members", description = "Member management by administrators")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/admin/members")
class AdminMemberController(
    private val members: AdminMemberUseCase,
) {
    @Operation(
        summary = "Search members",
        description =
            "Withdrawn members included. POST, because the search text is personal data and access logs keep query strings.",
    )
    @PostMapping("/search")
    suspend fun search(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @RequestBody req: MemberSearchRequest,
    ): PageResponse<AdminMemberResponse> {
        val actorId = AdminGuard.requireAdmin(userId, role)
        val filter =
            MemberFilter(
                text = req.q?.takeIf { it.isNotEmpty() }?.let(SearchText::parse),
                status = oneOf("status", req.status, MemberStatus.entries.associateBy { it.value }),
                role = oneOf("role", req.role, mapOf(AdminAccount.ROLE to AdminAccount.ROLE)),
                period = DateRange.parse(req.from, req.to),
            )
        val sort = Sort.parse(req.sort, mapOf("createdAt" to MemberSort.CREATED_AT), Sort.desc(MemberSort.CREATED_AT))
        return PageResponse.from(members.search(actorId, filter, PageQuery.of(req.page, req.size), sort), AdminMemberResponse::from)
    }

    @Operation(summary = "Read a member", description = "Withdrawn members included; 404 for an unknown one.")
    @GetMapping("/{id}")
    suspend fun get(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable id: String,
    ): AdminMemberResponse = AdminMemberResponse.from(members.get(AdminGuard.requireAdmin(userId, role), id))

    @Operation(
        summary = "Suspend a member",
        description = "Ends the member's sessions and refuses sign-in until the suspension is lifted; 409 for an admin.",
    )
    @PostMapping("/{id}/suspend")
    suspend fun suspendMember(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable id: String,
        @RequestBody req: ReasonRequest,
    ): ResponseEntity<Unit> {
        members.suspend(AdminGuard.requireAdmin(userId, role), id, Reason.parse(req.reason))
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Lift a suspension",
        description = "The member signs in again. A member who is not suspended stays as is.",
    )
    @PostMapping("/{id}/unsuspend")
    suspend fun unsuspend(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable id: String,
        @RequestBody req: ReasonRequest,
    ): ResponseEntity<Unit> {
        members.unsuspend(AdminGuard.requireAdmin(userId, role), id, Reason.parse(req.reason))
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Withdraw a member",
        description = "The member can restore the account within the retention period unless it is suspended; 409 for an admin.",
    )
    @PostMapping("/{id}/withdraw")
    suspend fun withdraw(
        @RequestHeader(TraceConstants.HEADER_USER_ID, required = false) userId: String?,
        @RequestHeader(TraceConstants.HEADER_USER_ROLE, required = false) role: String?,
        @PathVariable id: String,
        @RequestBody req: ReasonRequest,
    ): ResponseEntity<Unit> {
        members.withdraw(AdminGuard.requireAdmin(userId, role), id, Reason.parse(req.reason))
        return ResponseEntity.noContent().build()
    }
}
