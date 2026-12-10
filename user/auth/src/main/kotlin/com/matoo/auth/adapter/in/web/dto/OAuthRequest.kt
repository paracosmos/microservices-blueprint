package com.matoo.auth.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Size

/** Body of POST /api/v1/auth/oauth/{google,apple}. */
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
        description = "Apple sends the name only on the first sign-in, to the front end, which passes it on",
        requiredMode = Schema.RequiredMode.NOT_REQUIRED,
    )
    @field:Size(max = 50)
    val name: String? = null,
)
