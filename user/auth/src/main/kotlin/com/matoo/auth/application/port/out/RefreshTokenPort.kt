package com.matoo.auth.application.port.out

import com.matoo.auth.domain.model.IssuedToken
import com.matoo.auth.domain.model.RotateResult

/** Opaque, rotating refresh tokens kept on the server. */
interface RefreshTokenPort {
    /** Starts a new token family for a fresh sign-in. */
    suspend fun issue(memberId: String): IssuedToken

    /** Spends [token] and returns its successor. */
    suspend fun rotate(token: String): RotateResult

    /** Ends the family [token] belongs to. Unknown tokens are ignored. */
    suspend fun revoke(token: String)

    /** Ends every family of a member, as after a password change. */
    suspend fun revokeMember(memberId: String)
}
