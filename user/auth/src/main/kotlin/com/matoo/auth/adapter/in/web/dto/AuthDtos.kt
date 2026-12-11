package com.matoo.auth.adapter.`in`.web.dto

import com.fasterxml.jackson.annotation.JsonInclude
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
    @field:Schema(
        description = "linkToken of a provider sign-in answered with 409: the provider is linked once the password is right",
        requiredMode = Schema.RequiredMode.NOT_REQUIRED,
    )
    @field:Size(max = 128)
    val linkToken: String? = null,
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

/** Body of POST /api/v1/auth/password. Only the new password gets the length rule; a wrong current one is 403. */
data class PasswordChangeRequest(
    val currentPassword: String,
    @field:Valid
    val newPassword: PasswordType,
) {
    override fun toString(): String = "PasswordChangeRequest(masked)"
}

@Schema(description = "Token response (RFC 6749 section 5.1 field meanings, camelCase names).")
@JsonInclude(JsonInclude.Include.NON_NULL)
data class TokenResponse(
    val accessToken: String,
    val tokenType: String,
    val expiresIn: Long,
    val refreshToken: String,
    val refreshExpiresIn: Long,
    @field:Schema(description = "The provider a linkToken linked at this sign-in: google or github")
    val linkedProvider: String? = null,
) {
    companion object {
        fun of(tokens: SessionTokens) =
            TokenResponse(
                accessToken = tokens.access.token,
                tokenType = "Bearer",
                expiresIn = tokens.access.expiresIn,
                refreshToken = tokens.refresh.token,
                refreshExpiresIn = tokens.refresh.expiresIn,
                linkedProvider = tokens.linkedProvider?.name?.lowercase(),
            )
    }
}

@Schema(description = "How the member signs in.")
data class SignInMethodsResponse(
    @field:Schema(description = "Whether the account has a password")
    val password: Boolean,
    @field:Schema(description = "Linked providers: github, google")
    val providers: List<String>,
)
