package com.matoo.user.application.model

import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.terms.ConsentAction
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms

/** An answer to a terms version, with the language of the text the member saw. */
data class ConsentEntry(
    val termsId: String,
    val action: ConsentAction,
    val locale: SupportedLocale,
)

/** Agreements checked against the terms in effect: the only consent input sign-up accepts. */
class SignUpConsents internal constructor(
    val entries: List<ConsentEntry>,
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
