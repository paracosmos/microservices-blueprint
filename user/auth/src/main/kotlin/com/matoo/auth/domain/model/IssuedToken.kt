package com.matoo.auth.domain.model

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
)
