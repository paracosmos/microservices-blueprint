package com.matoo.auth.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "Authentication response. The issued JWT access/refresh token pair.")
data class AuthResponse(
    val accessToken: String,
    val refreshToken: String,
)
