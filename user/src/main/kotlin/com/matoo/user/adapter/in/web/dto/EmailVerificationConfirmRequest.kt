package com.matoo.user.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema

data class EmailVerificationConfirmRequest(
    @Schema(description = "The token in the mailed link", requiredMode = Schema.RequiredMode.REQUIRED)
    val token: String,
) {
    override fun toString(): String = "EmailVerificationConfirmRequest(masked)"
}
