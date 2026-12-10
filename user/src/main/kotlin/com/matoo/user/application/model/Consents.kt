package com.matoo.user.application.model

import com.matoo.user.domain.model.terms.ConsentAction
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms

/** Terms ids checked against the terms in effect: the only consent input sign-up accepts. */
class SignUpConsents internal constructor(
    val termsIds: List<String>,
) {
    companion object {
        /** No terms answered: for callers that do not exercise terms (tests, admin bootstrap). */
        val NONE = SignUpConsents(emptyList())
    }
}

/** A member's consent to one terms version in effect. */
data class ConsentStatus(
    val terms: Terms,
    /** The newest history entry, null if the member never answered. */
    val latest: ConsentRecord?,
) {
    val agreed: Boolean get() = latest?.action == ConsentAction.AGREED
}

/** A member's answers to the versions in effect. */
data class Consents(
    val items: List<ConsentStatus>,
    /** Required versions in effect the member has not agreed to. */
    val pendingRequired: List<String>,
)

/** A page of history entries. */
data class ConsentPage(
    val items: List<ConsentRecord>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
)
