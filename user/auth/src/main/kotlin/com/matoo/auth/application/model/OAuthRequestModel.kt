package com.matoo.auth.application.model

import com.matoo.core.dto.OAuthProvider

data class OAuthRequestModel(
    val code: String,
    val codeVerifier: String,
    val provider: OAuthProvider,
    /** Apple sends the name only on the first sign-in, to the front end. */
    val name: String? = null,
)
