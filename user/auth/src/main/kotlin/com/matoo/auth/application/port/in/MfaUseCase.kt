package com.matoo.auth.application.port.`in`

/** Turning TOTP on and off for the signed-in member. Every call is 404 while MFA is off. */
interface MfaUseCase {
    /** A new secret that waits for its first code; 409 when TOTP is already on. */
    suspend fun setup(memberId: String): TotpSetup

    /** Turns TOTP on with the first code of the waiting secret; returns the recovery codes, shown once. */
    suspend fun activate(
        memberId: String,
        code: String,
    ): List<String>

    /** Turns TOTP off and deletes the secret and recovery codes, after a fresh [code]. */
    suspend fun disable(
        memberId: String,
        code: String?,
    )

    /** Replaces the recovery codes after a fresh [code]; returns the new ones, shown once. 409 while TOTP is off. */
    suspend fun regenerateRecoveryCodes(
        memberId: String,
        code: String?,
    ): List<String>
}

/** A new secret, shown once. */
data class TotpSetup(
    /** Base32, for typing into the app by hand. */
    val secret: String,
    /** `otpauth://totp/...`, for a QR code. */
    val otpauthUri: String,
    val expiresIn: Long,
) {
    override fun toString(): String = "TotpSetup(secret=***, expiresIn=$expiresIn)"
}
