package com.matoo.auth.application.port.out

/**
 * Counts sign-in attempts per account (OWASP Authentication Cheat Sheet, "Login Throttling").
 * Per-address limits are the edge proxy's job.
 */
interface SignInThrottlePort {
    /**
     * Counts one attempt for [email] before the password is checked, so parallel guesses cannot
     * all pass a read-then-write check. Returns the seconds to wait once the attempts in the
     * window exceed the limit, otherwise null.
     */
    suspend fun attempt(email: String): Long?

    /** Forgets the attempts after a successful sign-in. */
    suspend fun reset(email: String)
}
