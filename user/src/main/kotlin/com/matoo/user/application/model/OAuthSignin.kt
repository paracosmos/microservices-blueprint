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

/** How a member signs in: a password, and linked providers in lower case ("github", "google"). */
data class SignInMethodsView(
    val password: Boolean,
    val emailVerified: Boolean,
    val providers: List<String>,
)
