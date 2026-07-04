package com.matoo.auth.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "인증 응답. 발급된 JWT 액세스/리프레시 토큰 쌍.")
data class AuthResponse(
    val accessToken: String,
    val refreshToken: String,
)
