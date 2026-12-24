package com.matoo.board.application.model

import com.matoo.user.contracts.MemberStatus

/** One member's public profile as user published it; the highest [version] wins. */
data class AuthorSnapshot(
    val userId: String,
    val nickname: String?,
    val avatarUrl: String?,
    val status: MemberStatus,
    val version: Long,
)
