package com.matoo.user.adapter.`in`.web.dto

import com.matoo.core.constant.EmailType
import com.matoo.core.constant.PasswordType
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid

data class LocalSignupRequest(
    @field:Valid
    @Schema(description = "Sign-up email", example = "user@matoo.com", requiredMode = Schema.RequiredMode.REQUIRED)
    val email: EmailType,
    @field:Valid
    @Schema(
        description = "Password. At least 8 characters, with at least one digit or special character.",
        example = "pass1234!",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val password: PasswordType,
    @Schema(description = "Display name (optional)", example = "Jane Doe", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    val name: String?,
)
