package com.matoo.auth.adapter.`in`.web.dto

import com.matoo.auth.domain.model.SessionTokens
import com.matoo.core.constant.PasswordType
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

/** Body of POST /api/v1/auth/signin. Length rules apply at sign-up only, so a policy change locks nobody out. */
data class SignInRequest(
    @field:NotBlank
    @field:Size(max = 254)
    val email: String,
    @field:NotBlank
    @field:Size(max = 128)
    val password: String,
) {
    override fun toString(): String = "SignInRequest(masked)"
}

/** Body of POST /api/v1/auth/refresh and /signout. */
data class RefreshRequest(
    @field:NotBlank
    val refreshToken: String,
) {
    override fun toString(): String = "RefreshRequest(masked)"
}

/** Body of POST /api/v1/auth/password. Only the new password gets the length rule. */
data class PasswordChangeRequest(
    @field:NotBlank
    @field:Size(max = 128)
    val currentPassword: String,
    @field:Valid
    val newPassword: PasswordType,
) {
    override fun toString(): String = "PasswordChangeRequest(masked)"
}

@Schema(description = "Token response (RFC 6749 section 5.1 field meanings, camelCase names).")
data class TokenResponse(
    val accessToken: String,
    val tokenType: String,
    val expiresIn: Long,
    val refreshToken: String,
    val refreshExpiresIn: Long,
) {
    companion object {
        fun of(tokens: SessionTokens) =
            TokenResponse(
                accessToken = tokens.access.token,
                tokenType = "Bearer",
                expiresIn = tokens.access.expiresIn,
                refreshToken = tokens.refresh.token,
                refreshExpiresIn = tokens.refresh.expiresIn,
            )
    }
}
