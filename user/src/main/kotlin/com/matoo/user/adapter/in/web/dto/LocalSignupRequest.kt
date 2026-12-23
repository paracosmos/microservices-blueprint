package com.matoo.user.adapter.`in`.web.dto

import com.matoo.core.constant.EmailType
import com.matoo.core.constant.PasswordType
import com.matoo.user.application.service.TermsApplicationService
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

/** Body of POST /api/v1/users. */
data class LocalSignupRequest(
    @field:Valid
    @Schema(description = "Sign-up email", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
    val email: EmailType,
    @field:Valid
    @Schema(
        description = "Password, 15 to 128 characters (NIST SP 800-63B-4)",
        example = "correct horse battery staple",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val password: PasswordType,
    // A loose cap on the raw input; Nickname decides (1 to 50 characters after trimming).
    @field:NotBlank
    @field:Size(max = 200)
    @Schema(
        description = "Display name, 1 to 50 characters without control or invisible characters",
        example = "kim",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val nickname: String,
    @Schema(description = "Ids of the terms versions agreed to; every required version in effect must be listed")
    @field:Size(max = TermsApplicationService.MAX_CONSENT_ITEMS)
    val agreedTermsIds: List<
        @Size(max = 36)
        String,
    > = emptyList(),
    @Schema(description = "ko or en: the language of mail and push, and the one the terms were shown in. Absent means ko", example = "ko")
    val locale: String? = null,
)
