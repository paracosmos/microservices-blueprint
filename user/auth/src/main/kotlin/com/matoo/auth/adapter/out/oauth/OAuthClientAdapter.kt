package com.matoo.auth.adapter.out.oauth

import com.matoo.auth.application.port.out.OAuthClientPort
import com.matoo.auth.application.port.out.OAuthStrategyPort
import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.auth.domain.model.OAuthUserInfo
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.springframework.stereotype.Component

@Component
class OAuthClientAdapter(
    private val strategies: List<OAuthStrategyPort>,
) : OAuthClientPort {
    private val strategyMap: Map<OAuthProvider, OAuthStrategyPort> =
        strategies.associateBy { it.provider }

    override suspend fun getExternalUserInfo(
        code: String,
        codeVerifier: String,
        provider: OAuthProvider,
        redirectUri: String?,
    ): OAuthUserInfo {
        val strategy =
            strategyMap[provider]
                ?: throw DomainException(ErrorCode.NOT_FOUND, "OAuth provider not enabled")
        return strategy.fetchUserInfo(code, codeVerifier, redirectUri)
    }
}
