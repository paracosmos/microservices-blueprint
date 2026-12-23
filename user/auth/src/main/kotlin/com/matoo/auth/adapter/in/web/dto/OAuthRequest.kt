package com.matoo.auth.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

/** Body of POST /api/v1/auth/oauth/{google,github}/link. */
data class OAuthRequest(
    @field:Schema(description = "Authorization code issued by the provider", requiredMode = Schema.RequiredMode.REQUIRED)
    val code: String,
    @field:Schema(
        description = "PKCE code verifier (RFC 7636): 43 to 128 unreserved characters",
        example = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val codeVerifier: String,
    @field:Schema(
        description = "Redirect URI that started the flow; must be one of the configured ones (exact match). Absent means the first one.",
        requiredMode = Schema.RequiredMode.NOT_REQUIRED,
    )
    val redirectUri: String? = null,
)
