package com.matoo.user.application.model

import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.provider.ProviderKey

data class OAuthSigninCommand(
    val email: String,
    val oauthProvider: ProviderKey,
    var providerUid: String,
    var providerName: String? = null,
    var providerPicture: String? = null,
    /** For a member created by this sign-in only. */
    val locale: SupportedLocale = SupportedLocale.DEFAULT,
)
