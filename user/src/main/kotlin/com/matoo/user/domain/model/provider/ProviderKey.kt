package com.matoo.user.domain.model.provider

import com.matoo.core.dto.OAuthProvider

enum class ProviderKey {
    GOOGLE,
    APPLE,
    LOCAL,
    ;

    companion object {
        fun fromOAuthProvider(provider: OAuthProvider): ProviderKey =
            when (provider) {
                OAuthProvider.GOOGLE -> GOOGLE
                OAuthProvider.APPLE -> APPLE
            }
    }
}
