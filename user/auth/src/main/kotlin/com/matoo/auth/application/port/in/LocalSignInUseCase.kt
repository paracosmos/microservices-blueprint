package com.matoo.auth.application.port.`in`

/** Linking an email and password sign-in to a signed-in member who signed up with a provider. */
interface LocalSignInUseCase {
    /** Mails a code to the account address. */
    suspend fun sendCode(memberId: String)

    /** Links [password] with the mailed [code]; a member with TOTP on sends a fresh [mfaCode]. Sessions stay. */
    suspend fun link(
        memberId: String,
        code: String,
        password: String,
        mfaCode: String?,
    )
}
