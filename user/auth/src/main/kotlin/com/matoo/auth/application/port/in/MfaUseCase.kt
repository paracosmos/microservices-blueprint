package com.matoo.auth.application.port.`in`

/** Turning TOTP on and off for the signed-in member. Every call is 404 while MFA is off. */
interface MfaUseCase {
    /** A new secret that waits for its first code; 409 when TOTP is already on. */
    suspend fun setup(memberId: String): TotpSetup

    /** Turns TOTP on with the first code of the waiting secret. */
    suspend fun activate(
        memberId: String,
        code: String,
    )

    /** Turns TOTP off and deletes the secret, after a fresh [code]. */
    suspend fun disable(
        memberId: String,
        code: String?,
    )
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
