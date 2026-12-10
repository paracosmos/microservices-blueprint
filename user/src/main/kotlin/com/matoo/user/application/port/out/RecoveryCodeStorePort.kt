package com.matoo.user.application.port.out

/**
 * Port for the recovery code store (short TTL, single use, attempt counter).
 *
 * Implemented by the Redis adapter. The adapter and properties own the TTL and the attempt limit;
 * the application service reaches the store only through this port.
 */
interface RecoveryCodeStorePort {
    /** Stores the code hash with a TTL (a new request overwrites it and resets the attempt counter). */
    suspend fun issue(
        email: String,
        codeHash: String,
    )

    /** Returns the stored code hash, or null if expired or never issued. */
    suspend fun find(email: String): String?

    /** Increments the attempt count by 1 and returns the new value (same TTL as the code). */
    suspend fun incrementAttempts(email: String): Long

    /** Deletes the code and the attempt counter at once (single use / too many attempts). */
    suspend fun invalidate(email: String)
}
