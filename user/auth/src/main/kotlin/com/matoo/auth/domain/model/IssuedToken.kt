package com.matoo.auth.domain.model

import com.matoo.core.dto.OAuthProvider

/** A token and its lifetime in seconds. */
data class IssuedToken(
    val token: String,
    val expiresIn: Long,
) {
    override fun toString(): String = "IssuedToken(token=***, expiresIn=$expiresIn)"
}

/** What a sign-in or refresh returns: a short-lived access token and the next refresh token. */
data class SessionTokens(
    val access: IssuedToken,
    val refresh: IssuedToken,
    /** The provider this sign-in linked with a link token, if any. */
    val linkedProvider: OAuthProvider? = null,
)

/** What a password sign-in returns. */
sealed interface SignInOutcome {
    data class Tokens(
        val tokens: SessionTokens,
    ) : SignInOutcome

    /** TOTP is on: [mfaToken] and a code finish the sign-in. */
    data class MfaRequired(
        val required: MfaPending,
    ) : SignInOutcome
}

/** The token that waits for the one-time code, and its lifetime in seconds. */
data class MfaPending(
    val mfaToken: String,
    val expiresIn: Long,
) {
    override fun toString(): String = "MfaPending(mfaToken=***, expiresIn=$expiresIn)"
}

/** What a provider sign-in returns. */
sealed interface OAuthOutcome {
    /** TOTP is on: [mfaToken] and a code finish the sign-in. */
    data class MfaRequired(
        val required: MfaPending,
    ) : OAuthOutcome

    data class Tokens(
        val tokens: SessionTokens,
    ) : OAuthOutcome

    /** The account holding the email needs a sign-in first; [linkToken] links the provider then. */
    data class LinkRequired(
        val provider: OAuthProvider,
        val linkToken: String,
    ) : OAuthOutcome {
        override fun toString(): String = "LinkRequired(provider=$provider, linkToken=***)"
    }
}
