package com.matoo.auth.application.port.out

import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.auth.domain.model.OAuthUserInfo

fun interface OAuthClientPort {
    suspend fun getExternalUserInfo(
        code: String,
        codeVerifier: String,
        provider: OAuthProvider,
        redirectUri: String?,
    ): OAuthUserInfo
}
