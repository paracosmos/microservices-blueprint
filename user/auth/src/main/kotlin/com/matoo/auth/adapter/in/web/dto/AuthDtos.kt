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

/** Body of POST /api/v1/auth/identities/local. */
data class LocalLinkRequest(
    @field:NotBlank
    @field:Size(max = 64)
    @field:Schema(description = "From the mail of POST /api/v1/auth/identities/local/code")
    val code: String,
    @field:Valid
    @field:Schema(description = "15 to 128 characters")
    val password: PasswordType,
) {
    override fun toString(): String = "LocalLinkRequest(masked)"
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
    @field:Schema(description = "Whether the account email is verified")
    val emailVerified: Boolean,
    @field:Schema(description = "Linked providers: github, google")
    val providers: List<String>,
    @field:Schema(description = "Whether the server offers TOTP (auth.mfa.enabled)")
    val totpAvailable: Boolean,
    @field:Schema(description = "Whether the member has TOTP on")
    val totpEnabled: Boolean,
    @field:Schema(description = "Unused recovery codes; 0 while TOTP is off")
    val recoveryCodesLeft: Int,
    @field:Schema(description = "The account holds the admin role, but its tokens leave the role out until TOTP is on")
    val adminTotpRequired: Boolean,
)

/** Body of POST /api/v1/auth/mfa/verify. */
data class MfaVerifyRequest(
    @field:NotBlank
    @field:Size(max = 128)
    @field:Schema(description = "From the 403 of the sign-in")
    val mfaToken: String,
    @field:NotBlank
    @field:Size(max = 64)
    @field:Schema(description = "Six digits from the authenticator app, or an unused recovery code")
    val code: String,
) {
    override fun toString(): String = "MfaVerifyRequest(masked)"
}

/** Body of POST /api/v1/auth/mfa/totp/activate. */
data class MfaCodeRequest(
    @field:NotBlank
    @field:Size(max = 16)
    @field:Schema(description = "Six digits from the authenticator app")
    val code: String,
) {
    override fun toString(): String = "MfaCodeRequest(masked)"
}

@Schema(description = "A new TOTP secret, shown once.")
data class TotpSetupResponse(
    @field:Schema(description = "Base32, for typing into the app by hand")
    val secret: String,
    @field:Schema(description = "otpauth://totp/... : show it as a QR code")
    val otpauthUri: String,
    @field:Schema(description = "Seconds left to confirm it with a code")
    val expiresIn: Long,
) {
    override fun toString(): String = "TotpSetupResponse(masked)"
}

@Schema(description = "Single-use recovery codes, shown once: only their hashes are stored.")
data class RecoveryCodesResponse(
    @field:Schema(description = "Each works once in place of a code from the app")
    val recoveryCodes: List<String>,
) {
    override fun toString(): String = "RecoveryCodesResponse(masked)"
}
