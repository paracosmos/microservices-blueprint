package com.matoo.user.adapter.`in`.web.dto

import com.matoo.user.application.model.AdminMember
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(description = "Which members to list")
data class MemberSearchRequest(
    @field:Schema(description = "Page number from 0, at most 1000")
    val page: Int = 0,
    @field:Schema(description = "Items on a page, at most 100; 0 means 20")
    val size: Int = 0,
    @field:Schema(description = "Part of the email or the nickname, at most 100 characters, case ignored")
    val q: String? = null,
    @field:Schema(description = "active, suspended or withdrawn")
    val status: String? = null,
    @field:Schema(description = "admin")
    val role: String? = null,
    @field:Schema(description = "First day of sign-up, YYYY-MM-DD (UTC), inclusive")
    val from: String? = null,
    @field:Schema(description = "Last day of sign-up, YYYY-MM-DD (UTC), inclusive")
    val to: String? = null,
    @field:Schema(description = "createdAt,desc (default) or createdAt,asc")
    val sort: String? = null,
)

@Schema(description = "A member as administrators see it")
data class AdminMemberResponse(
    val id: String,
    val email: String,
    val nickname: String,
    @field:Schema(description = "admin, or null")
    val role: String?,
    @field:Schema(description = "active, suspended or withdrawn (also when suspended as well)")
    val status: String,
    val emailVerified: Boolean,
    val createdAt: Instant,
    val suspendedAt: Instant?,
    val withdrawnAt: Instant?,
) {
    companion object {
        fun from(m: AdminMember) =
            AdminMemberResponse(
                id = m.id,
                email = m.email,
                nickname = m.nickname,
                role = m.role,
                status = m.status.value,
                emailVerified = m.emailVerified,
                createdAt = m.createdAt,
                suspendedAt = m.suspendedAt,
                withdrawnAt = m.withdrawnAt,
            )
    }
}
