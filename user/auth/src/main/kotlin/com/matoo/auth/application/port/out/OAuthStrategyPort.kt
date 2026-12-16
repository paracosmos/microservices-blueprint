package com.matoo.auth.application.port.out

import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.auth.domain.model.OAuthUserInfo

interface OAuthStrategyPort {
    val provider: OAuthProvider

    suspend fun fetchUserInfo(
        code: String,
        codeVerifier: String,
        redirectUri: String? = null,
    ): OAuthUserInfo
}
