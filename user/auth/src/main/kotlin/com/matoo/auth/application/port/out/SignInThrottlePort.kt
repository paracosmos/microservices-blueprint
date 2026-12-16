package com.matoo.auth.application.port.out

/** What a failure counter is kept for. Each kind has its own key space, so one cannot fill the other. */
sealed interface ThrottleKey {
    /** Sign-in with this email (trimmed, case ignored). */
    data class SignIn(
        val email: String,
    ) : ThrottleKey

    /** Password change of this member id. */
    data class PasswordChange(
        val memberId: String,
    ) : ThrottleKey

    /** One-time codes of this member id: sign-in, setup and step-up. */
    data class Mfa(
        val memberId: String,
    ) : ThrottleKey
}

/**
 * Counts failed attempts per account (OWASP Authentication Cheat Sheet, "Login Throttling").
 * Per-address limits are the edge proxy's job.
 */
interface SignInThrottlePort {
    /**
     * Counts one attempt before the password is checked, so parallel guesses cannot all pass a
     * read-then-write check. Returns the seconds to wait once the window's attempts exceed the limit.
     */
    suspend fun attempt(key: ThrottleKey): Long?

    /** Forgets the attempts after a success. */
    suspend fun reset(key: ThrottleKey)
}
