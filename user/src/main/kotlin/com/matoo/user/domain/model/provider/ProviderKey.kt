package com.matoo.user.domain.model.provider

import com.matoo.core.dto.OAuthProvider

enum class ProviderKey {
    GOOGLE,
    GITHUB,
    LOCAL,
    ;

    companion object {
        fun fromOAuthProvider(provider: OAuthProvider): ProviderKey =
            when (provider) {
                OAuthProvider.GOOGLE -> GOOGLE
                OAuthProvider.GITHUB -> GITHUB
            }
    }
}
