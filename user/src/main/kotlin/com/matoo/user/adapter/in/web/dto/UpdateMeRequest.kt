package com.matoo.user.adapter.`in`.web.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Size

/** Body of PATCH /api/v1/users/me; at least one field is required. */
data class UpdateMeRequest(
    @field:Size(max = 200)
    @Schema(
        description = "New display name, 1 to 50 characters without control or invisible characters",
        example = "lee",
    )
    val nickname: String? = null,
    @Schema(description = "ko or en: the language of mail and push", example = "en")
    val locale: String? = null,
)
