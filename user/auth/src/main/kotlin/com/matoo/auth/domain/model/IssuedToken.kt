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

/** What a provider sign-in returns. */
sealed interface OAuthOutcome {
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
