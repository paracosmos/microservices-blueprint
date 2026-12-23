package com.matoo.auth.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

/** Body of POST /api/v1/auth/oauth/{google,github}. */
data class OAuthSignInCodeRequest(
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
    @field:Schema(
        description = "ko or en: the language of mail and push of a new member. Absent means ko; an existing member keeps theirs.",
        requiredMode = Schema.RequiredMode.NOT_REQUIRED,
    )
    val locale: String? = null,
)
