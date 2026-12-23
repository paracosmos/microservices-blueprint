package com.matoo.user.adapter.`in`.web.dto

import com.matoo.user.application.model.ConsentStatus
import com.matoo.user.application.model.Consents
import com.matoo.user.application.service.TermsApplicationService
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.Size
import java.time.Instant

data class TermsResponse(
    val id: String,
    val kind: String,
    val version: String,
    val title: String,
    val content: String,
    val contentUrl: String?,
    val required: Boolean,
    val effectiveAt: Instant,
    /** Language of [title] and [content]. */
    val locale: String,
) {
    companion object {
        fun from(t: Terms) =
            TermsResponse(t.id, t.kind.name, t.version, t.title, t.content, t.contentUrl, t.required, t.effectiveAt, t.locale.tag)
    }
}

data class ConsentStatusResponse(
    val terms: TermsResponse,
    val agreed: Boolean,
    /** Time of the latest answer; null if the member never answered. */
    val answeredAt: Instant?,
) {
    companion object {
        fun from(s: ConsentStatus) = ConsentStatusResponse(TermsResponse.from(s.terms), s.agreed, s.latest?.occurredAt)
    }
}

data class ConsentsResponse(
    val items: List<ConsentStatusResponse>,
    /** Required versions in effect the member has not agreed to. */
    val pendingRequired: List<String>,
) {
    companion object {
        fun from(c: Consents) = ConsentsResponse(c.items.map(ConsentStatusResponse::from), c.pendingRequired)
    }
}

data class ConsentAnswer(
    @field:Size(max = 36)
    val termsId: String,
    val agreed: Boolean,
)

data class ConsentAnswersRequest(
    @field:Valid
    @field:Size(max = TermsApplicationService.MAX_CONSENT_ITEMS)
    val answers: List<ConsentAnswer>,
    @field:Schema(description = "ko or en: the language the terms were shown in. Absent means ko")
    val locale: String? = null,
)

data class ConsentRecordResponse(
    val termsId: String,
    val action: String,
    val occurredAt: Instant,
) {
    companion object {
        fun from(r: ConsentRecord) = ConsentRecordResponse(r.termsId, r.action.value, r.occurredAt)
    }
}
