package com.matoo.core.constant

/**
 * Redis keys one module writes and another reads: the revocation list between user and board (a member is revoked while
 * [key] exists), and the hold between user and auth ([resetHoldKey]).
 */
object MemberRevocation {
    /** Prefix of a revoked member's key; the member id follows. */
    const val KEY_PREFIX = "auth:deny:"

    /** Kept on top of the access token lifetime: covers the edge's JWT clock skew (Envoy's default is 60 s) and a refresh in flight. */
    const val TTL_MARGIN_SECS = 120L

    fun key(memberId: IdType): String = KEY_PREFIX + memberId

    /** How long a revoked member stays listed for an access token lifetime of [accessTtlSecs]. */
    fun ttlSecs(accessTtlSecs: Long): Long = accessTtlSecs + TTL_MARGIN_SECS

    /** Prefix of the hold on adding sign-in methods after a password reset; it lives as long as a revoked member's entry. */
    const val RESET_HOLD_PREFIX = "auth:reset-hold:"

    fun resetHoldKey(memberId: IdType): String = RESET_HOLD_PREFIX + memberId

    /** Prefix of the lock that serializes one member's withdrawal, restore, recovery and password reset. */
    const val LOCK_PREFIX = "auth:member-lock:"

    /** A held lock expires after this, so a crashed holder frees it; it outlasts the 30 s wait for a database connection. */
    const val LOCK_TTL_SECS = 60L

    /** The Redis key of a member's account lock. */
    fun lockKey(memberId: IdType): String = LOCK_PREFIX + memberId
}
