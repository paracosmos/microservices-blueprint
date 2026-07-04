package com.matoo.user.adapter.`in`.web.dto

import com.matoo.user.application.model.AgreeTermCommand
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotEmpty

data class AgreeTermsRequest(
    @field:NotEmpty
    @Schema(description = "약관 동의 항목 목록", requiredMode = Schema.RequiredMode.REQUIRED)
    val agreeTerms: List<AgreeTerm>,
) {
    data class AgreeTerm(
        @Schema(description = "약관 ID", example = "01J...", requiredMode = Schema.RequiredMode.REQUIRED)
        val id: String,
        @Schema(description = "동의 여부", example = "true", requiredMode = Schema.RequiredMode.REQUIRED)
        val agree: Boolean,
    ) {
        fun toCommand(): AgreeTermCommand = AgreeTermCommand(id = id, agree = agree)
    }
}
