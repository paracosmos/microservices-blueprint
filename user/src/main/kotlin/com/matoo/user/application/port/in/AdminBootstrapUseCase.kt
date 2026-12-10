package com.matoo.user.application.port.`in`

/** Startup-only creation of the first administrator; there is no API for it. */
interface AdminBootstrapUseCase {
    /** Creates an admin unless one exists; an existing member's email is left unchanged. */
    suspend fun bootstrapAdmin(
        email: String,
        password: String,
    ): AdminCreation

    /** Creates an admin only into a database with no members at all (not even withdrawn ones). */
    suspend fun seedAdmin(
        email: String,
        password: String,
    ): AdminCreation
}

enum class AdminCreation {
    CREATED,
    ADMIN_EXISTS,
    NOT_EMPTY,
    EMAIL_TAKEN,
}
