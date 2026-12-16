package com.matoo.user.application.port.`in`

interface PasswordResetUseCase {
    /** Mails a reset code to an active member with a password; does nothing otherwise, without telling the caller. */
    suspend fun requestReset(email: String)

    /**
     * Stores [newPassword] for the member the mailed [code] belongs to and ends every session. Every wrong email or code
     * fails as the same BAD_REQUEST; CONFLICT while another change to the account runs, SERVICE_UNAVAILABLE when the
     * code or session store does not answer, the password unchanged.
     */
    suspend fun confirmReset(
        email: String,
        code: String,
        newPassword: String,
    )
}
