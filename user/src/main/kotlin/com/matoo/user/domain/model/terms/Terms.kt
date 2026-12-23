package com.matoo.user.domain.model.terms

import com.matoo.user.domain.model.SupportedLocale
import java.time.Instant

/** Kind of a terms document. Each kind has its own version line. */
enum class TermsKind {
    TOS,
    PRIVACY,
    MARKETING,
}

/** One published version of a terms document, in the original or a translation. */
data class Terms(
    val id: String,
    val kind: TermsKind,
    val version: String,
    val title: String,
    val content: String,
    val contentUrl: String?,
    /** Sign-up needs consent to every required version in effect. */
    val required: Boolean,
    /** In effect from this time until a newer version of the kind is. */
    val effectiveAt: Instant,
    /** Language of [title] and [content]. */
    val locale: SupportedLocale = SupportedLocale.DEFAULT,
)

/** What a member did with a terms version; stored lowercase. */
enum class ConsentAction(
    val value: String,
) {
    AGREED("agreed"),
    WITHDRAWN("withdrawn"),
    ;

    companion object {
        fun parse(value: String): ConsentAction = entries.firstOrNull { it.value == value } ?: error("unknown consent action $value")
    }
}

/** One entry of a member's consent history. Entries are never changed. */
data class ConsentRecord(
    val termsId: String,
    val action: ConsentAction,
    val occurredAt: Instant,
)
