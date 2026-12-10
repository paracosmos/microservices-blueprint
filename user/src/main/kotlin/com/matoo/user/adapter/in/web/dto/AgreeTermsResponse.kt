package com.matoo.user.adapter.`in`.web.dto

import com.matoo.user.domain.model.terms.UserTermsAgreement
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(description = "User terms consent response")
data class AgreeTermsResponse(
    val userId: String,
    val termsId: String,
    val agree: Boolean,
    val agreeAt: Instant?,
    val updatedAt: Instant?,
) {
    companion object {
        fun from(model: UserTermsAgreement): AgreeTermsResponse =
            AgreeTermsResponse(
                userId = model.userId,
                termsId = model.termsId,
                agree = model.agree,
                agreeAt = model.createdAt,
                updatedAt = model.updatedAt,
            )
    }
}
