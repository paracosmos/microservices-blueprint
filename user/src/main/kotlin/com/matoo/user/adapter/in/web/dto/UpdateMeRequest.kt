package com.matoo.user.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

/** Body of PATCH /api/v1/users/me. */
data class UpdateMeRequest(
    @field:NotBlank
    @field:Size(max = 200)
    @Schema(
        description = "New display name, 1 to 50 characters without control or invisible characters",
        example = "lee",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val nickname: String,
)
