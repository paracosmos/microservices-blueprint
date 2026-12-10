package com.matoo.auth.domain.model

/** The outcome of spending a refresh token. */
sealed interface RotateResult {
    data class Rotated(
        val memberId: String,
        val refresh: IssuedToken,
    ) : RotateResult

    /** Unknown, expired or revoked. */
    data object Invalid : RotateResult

    /** Already spent and outside the grace window: the session was revoked (RFC 9700 4.14.2). */
    data object Reused : RotateResult
}
