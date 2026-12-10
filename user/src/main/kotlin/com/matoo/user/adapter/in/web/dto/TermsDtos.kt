package com.matoo.user.adapter.`in`.web.dto

import com.matoo.user.application.model.ConsentStatus
import com.matoo.user.application.model.Consents
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms
import jakarta.validation.constraints.NotNull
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
) {
    companion object {
        fun from(t: Terms) = TermsResponse(t.id, t.kind.name, t.version, t.title, t.content, t.contentUrl, t.required, t.effectiveAt)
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
    @field:NotNull
    val termsId: String,
    @field:NotNull
    val agreed: Boolean,
)

data class ConsentAnswersRequest(
    val answers: List<ConsentAnswer>,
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

/** `{items, page, size, totalElements}`, the list shape of both services. */
data class TermsPageResponse<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
)
