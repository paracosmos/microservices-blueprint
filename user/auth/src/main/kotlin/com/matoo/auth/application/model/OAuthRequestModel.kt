package com.matoo.auth.application.model

import com.matoo.auth.domain.model.OAuthProvider

data class OAuthRequestModel(
    val code: String,
    val codeVerifier: String,
    val provider: OAuthProvider,
    val redirectUri: String? = null,
    /** Language of mail for a member created by the sign-in; null means the default. */
    val locale: String? = null,
)
