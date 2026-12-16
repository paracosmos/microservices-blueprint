package com.matoo.user.application.model

/** Outcome of a password change; the new password's length is checked at the boundary. */
enum class PasswordChange {
    CHANGED,
    WRONG_PASSWORD,

    /** The account signs in with OAuth only. */
    NO_PASSWORD,
    NOT_FOUND,
}
