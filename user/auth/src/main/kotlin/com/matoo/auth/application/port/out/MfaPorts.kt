package com.matoo.auth.application.port.out

/** What auth needs to know about a member's second factor. */
data class MfaAccount(
    /** The label authenticator apps show. */
    val email: String?,
    /** The sealed TOTP secret; null while TOTP is off. */
    val totpSecret: String?,
) {
    override fun toString(): String = "MfaAccount(totpSecret=${if (totpSecret == null) "null" else "***"})"
}

/** A first factor that passed, waiting for the member's one-time code. */
data class MfaChallenge(
    val memberId: String,
    /** A pending provider link, applied once the code is right. */
    val linkToken: String?,
) {
    override fun toString(): String = "MfaChallenge(memberId=$memberId)"
}

/** Short-lived second-factor state; the same Redis keys as the Rust services. */
interface MfaStorePort {
    /** Keeps [challenge] for [ttlSecs] and returns its opaque token. */
    suspend fun saveChallenge(
        challenge: MfaChallenge,
        ttlSecs: Long,
    ): String

    /** The challenge of [token], left in place for another try. */
    suspend fun challenge(token: String): MfaChallenge?

    /** Ends the challenge; true for the one caller that removed it. */
    suspend fun endChallenge(token: String): Boolean

    /** Keeps a sealed secret waiting for its first code, replacing an earlier one of the member. */
    suspend fun saveEnrollment(
        memberId: String,
        sealed: String,
        ttlSecs: Long,
    )

    suspend fun enrollment(memberId: String): String?

    suspend fun endEnrollment(memberId: String)

    /** Marks a time step as used by the member; false if it was already used (RFC 6238 section 5.2). */
    suspend fun spendStep(
        memberId: String,
        step: Long,
    ): Boolean
}

/** Seals TOTP secrets for storage, bound to the member's row. */
interface SecretSealerPort {
    fun seal(
        memberId: String,
        secret: ByteArray,
    ): String

    /** The secret, or null when [sealed] was not sealed with this key for this member. */
    fun open(
        memberId: String,
        sealed: String,
    ): ByteArray?
}
