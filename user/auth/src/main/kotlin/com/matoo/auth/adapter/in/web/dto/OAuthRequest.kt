package com.matoo.auth.adapter.`in`.web.dto

import com.matoo.core.dto.OAuthProvider
import io.swagger.v3.oas.annotations.media.Schema

data class OAuthRequest(
    @field:Schema(
        description = "Authorization code issued by the OAuth provider",
        example = "4/0AeaYSHA...",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val code: String,
    @field:Schema(
        description = "PKCE code verifier",
        example = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val codeVerifier: String,
    @field:Schema(
        description = "OAuth provider type",
        example = "GOOGLE",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val provider: OAuthProvider,
)
