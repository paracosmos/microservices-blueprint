package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType

/** Tokens that verify a member's email. The store keeps only a hash and limits how many are issued. */
interface VerificationTokenPort {
    /** Issues a token, or tells how long to wait; a refused request counts for nothing. */
    suspend fun issue(userId: IdType): TokenIssue

    /** The member a live token was issued to. */
    suspend fun owner(token: String): IdType?

    suspend fun drop(token: String)
}

sealed interface TokenIssue {
    class Issued(
        val token: String,
    ) : TokenIssue

    /** Too soon, or a daily limit is reached. */
    data class Wait(
        val retryAfterSecs: Long,
    ) : TokenIssue
}
