package com.matoo.auth.application.port.out

/** A member's TOTP as the member store keeps it: the sealed secret and the version of the key that sealed it. */
data class StoredTotp(
    /** `Base64(nonce || ciphertext || tag)`. */
    val sealed: String,
    val keyVersion: Short,
) {
    override fun toString(): String = "StoredTotp(sealed=***, keyVersion=$keyVersion)"
}

/** What auth needs to know about a member's second factor. */
data class MfaAccount(
    /** The label authenticator apps show. */
    val email: String?,
    /** The sealed TOTP secret; null while TOTP is off. */
    val totp: StoredTotp?,
    /** Recovery codes not used yet. */
    val recoveryCodesLeft: Int = 0,
) {
    override fun toString(): String = "MfaAccount(totp=$totp, recoveryCodesLeft=$recoveryCodesLeft)"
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
}

/** Seals TOTP secrets for storage, bound to the member's row, with versioned keys. */
interface SecretSealerPort {
    /** The version of the current key, the one [seal] uses. */
    val currentVersion: Short

    fun seal(
        memberId: String,
        secret: ByteArray,
    ): StoredTotp

    /** The secret, or null when no configured key of its version opens it for this member. */
    fun open(
        memberId: String,
        stored: StoredTotp,
    ): ByteArray?
}
