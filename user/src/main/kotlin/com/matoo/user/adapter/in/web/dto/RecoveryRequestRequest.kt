package com.matoo.user.adapter.`in`.web.dto

import com.matoo.core.constant.EmailType
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid

data class RecoveryRequestRequest(
    @field:Valid
    @Schema(description = "Email of the account to restore", example = "user@matoo.com", requiredMode = Schema.RequiredMode.REQUIRED)
    val email: EmailType,
)
