package com.matoo.user.adapter.`in`.web.dto

import com.matoo.core.constant.EmailType
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank

data class RecoveryConfirmRequest(
    @field:Valid
    @Schema(description = "Email of the account to restore", example = "user@matoo.com", requiredMode = Schema.RequiredMode.REQUIRED)
    val email: EmailType,
    @field:NotBlank(message = "복구 코드는 필수 입력 값입니다.")
    @Schema(description = "Recovery code received by email", example = "A1B2C3D4", requiredMode = Schema.RequiredMode.REQUIRED)
    val code: String,
)
