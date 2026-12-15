package com.matoo.user.application.model

import com.matoo.core.constant.IdType

/** Outcome of an OAuth sign-in. */
sealed interface OAuthSignin {
    data class SignedIn(
        val member: SigninQuery,
    ) : OAuthSignin

    /**
     * An active account whose email was never verified holds the provider's email. Its owner links the
     * identity by signing in to it first; it is never linked automatically (pre-account hijacking).
     */
    data class LinkRequired(
        val userId: IdType,
    ) : OAuthSignin
}

/** The active member's email and sealed TOTP secret (null while TOTP is off); auth owns the format. */
data class TotpRecord(
    val email: String,
    val sealedSecret: String?,
) {
    override fun toString(): String = "TotpRecord(sealedSecret=${if (sealedSecret == null) "null" else "***"})"
}

/** How a member signs in: a password, and linked providers in lower case ("github", "google"). */
data class SignInMethodsView(
    val password: Boolean,
    val providers: List<String>,
)
