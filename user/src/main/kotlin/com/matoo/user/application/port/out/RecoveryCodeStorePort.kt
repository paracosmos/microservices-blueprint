package com.matoo.user.application.port.out

/**
 * Port for the store of mailed codes (short TTL, single use, attempt counter). Account recovery, password reset and
 * linking an email and password sign-in each have their own store, so a code works only for its purpose.
 *
 * Implemented by the Redis adapter. The adapter and properties own the TTL and the attempt limit;
 * the application service reaches the store only through this port.
 */
interface RecoveryCodeStorePort {
    /**
     * Stores the code hash with a TTL and returns true; a new code overwrites the old one, keeps the attempt counter
     * and keeps it alive at least as long as the code. Returns false, storing nothing, within the cooldown of the
     * last code or while the attempts are used up.
     */
    suspend fun issue(
        email: String,
        codeHash: String,
    ): Boolean

    /** Returns the stored code hash, or null if expired or never issued. */
    suspend fun find(email: String): String?

    /** Increments the attempt count and returns it; the count lives for one code TTL from the first attempt. */
    suspend fun incrementAttempts(email: String): Long

    /** Deletes the code only (too many attempts); the attempt counter runs out its window. */
    suspend fun invalidate(email: String)

    /** Spends the code and its counter if it is still [codeHash]; false otherwise, leaving a newer code alone. */
    suspend fun consume(
        email: String,
        codeHash: String,
    ): Boolean

    /** Deletes the code and the attempt counter (successful recovery). */
    suspend fun clear(email: String)
}
