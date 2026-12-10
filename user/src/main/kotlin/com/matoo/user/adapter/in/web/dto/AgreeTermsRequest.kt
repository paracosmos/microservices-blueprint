package com.matoo.user.adapter.`in`.web.dto

import com.matoo.user.application.model.AgreeTermCommand
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotEmpty

data class AgreeTermsRequest(
    @field:NotEmpty
    @Schema(description = "Terms consent items", requiredMode = Schema.RequiredMode.REQUIRED)
    val agreeTerms: List<AgreeTerm>,
) {
    data class AgreeTerm(
        @Schema(description = "Terms ID", example = "01J...", requiredMode = Schema.RequiredMode.REQUIRED)
        val id: String,
        @Schema(description = "Whether agreed", example = "true", requiredMode = Schema.RequiredMode.REQUIRED)
        val agree: Boolean,
    ) {
        fun toCommand(): AgreeTermCommand = AgreeTermCommand(id = id, agree = agree)
    }
}
