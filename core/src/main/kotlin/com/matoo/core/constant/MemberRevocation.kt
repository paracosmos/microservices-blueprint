package com.matoo.core.constant

/** The revocation list between user (writer) and board (reader): a member is revoked while [key] exists in Redis. */
object MemberRevocation {
    /** Prefix of a revoked member's key; the member id follows. */
    const val KEY_PREFIX = "auth:deny:"

    /** Kept on top of the access token lifetime: covers the edge's JWT clock skew (Envoy's default is 60 s) and a refresh in flight. */
    const val TTL_MARGIN_SECS = 120L

    fun key(memberId: IdType): String = KEY_PREFIX + memberId

    /** How long a revoked member stays listed for an access token lifetime of [accessTtlSecs]. */
    fun ttlSecs(accessTtlSecs: Long): Long = accessTtlSecs + TTL_MARGIN_SECS

    /** Prefix of the lock that serializes one member's withdrawal and restore. */
    const val LOCK_PREFIX = "auth:member-lock:"

    /** A held lock expires after this, so a crashed holder frees it. */
    const val LOCK_TTL_SECS = 30L

    fun lockKey(memberId: IdType): String = LOCK_PREFIX + memberId
}
