package com.matoo.user.adapter.`in`.web.dto

import com.matoo.core.constant.EmailType
import com.matoo.core.constant.PasswordType
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid

data class PasswordResetRequest(
    @field:Valid
    @Schema(description = "Email of the account", example = "user@matoo.com", requiredMode = Schema.RequiredMode.REQUIRED)
    val email: EmailType,
)

data class PasswordResetConfirmRequest(
    @field:Valid
    @Schema(description = "Email of the account", example = "user@matoo.com", requiredMode = Schema.RequiredMode.REQUIRED)
    val email: EmailType,
    @Schema(description = "Reset code received by email", example = "A1B2C3D4", requiredMode = Schema.RequiredMode.REQUIRED)
    val code: String,
    @field:Valid
    @Schema(description = "15 to 128 characters", requiredMode = Schema.RequiredMode.REQUIRED)
    val newPassword: PasswordType,
) {
    override fun toString(): String = "PasswordResetConfirmRequest(masked)"
}
