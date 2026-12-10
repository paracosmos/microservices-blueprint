package com.matoo.user.application.port.`in`

/** Startup-only creation of an administrator; there is no API for it. */
interface AdminBootstrapUseCase {
    /** Creates an admin with a password; false when the email is already a member's (left unchanged). */
    suspend fun createAdmin(
        email: String,
        password: String,
    ): Boolean

    suspend fun hasAdmin(): Boolean
}
