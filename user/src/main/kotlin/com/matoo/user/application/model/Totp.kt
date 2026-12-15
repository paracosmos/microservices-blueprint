package com.matoo.user.application.model

/** A member's sealed TOTP secret and the version of the key that sealed it; the auth module owns the format. */
data class TotpSecret(
    val sealed: String,
    val keyVersion: Short,
) {
    override fun toString(): String = "TotpSecret(sealed=***, keyVersion=$keyVersion)"
}

/** The active member's second factor: [secret] is null while TOTP is off. */
data class TotpRecord(
    val email: String,
    val secret: TotpSecret?,
    val recoveryCodesLeft: Int,
)

/** A member whose secret a key other than the current one sealed, for re-encryption. */
data class SealedTotp(
    val userId: String,
    val secret: TotpSecret,
)
