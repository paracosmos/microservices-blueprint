package com.matoo.auth.application.model

import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.core.constant.EmailType
import jakarta.validation.Valid

data class OAuthSigninRequest(
    @field:Valid
    val email: EmailType,
    val oauthProvider: OAuthProvider,
    var providerUid: String,
    var providerName: String? = null,
    var providerPicture: String? = null,
    /** For a member created by this sign-in only; null means the default. */
    val locale: String? = null,
)
