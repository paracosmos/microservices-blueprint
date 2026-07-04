package com.matoo.user.adapter.`in`.web.dto

import com.matoo.core.constant.EmailType
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid

data class RecoveryRequestRequest(
    @field:Valid
    @Schema(description = "복구할 계정 이메일", example = "user@matoo.com", requiredMode = Schema.RequiredMode.REQUIRED)
    val email: EmailType,
)
