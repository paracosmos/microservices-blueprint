package com.matoo.auth.domain.model

/** A member as auth sees it. [role] is null for ordinary members and "admin" for admins. */
data class Member(
    val id: String,
    val role: String? = null,
)
