package com.matoo.user.application.port.out

/**
 * Port for the recovery code store (short TTL, single use, attempt counter).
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

    /** Deletes the code and the attempt counter (successful recovery). */
    suspend fun clear(email: String)
}
