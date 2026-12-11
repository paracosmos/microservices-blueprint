package com.matoo.auth.application.port.out

import com.matoo.auth.domain.model.OAuthUserInfo
import com.matoo.core.dto.OAuthProvider

fun interface OAuthClientPort {
    suspend fun getExternalUserInfo(
        code: String,
        codeVerifier: String,
        provider: OAuthProvider,
        redirectUri: String? = null,
    ): OAuthUserInfo
}
