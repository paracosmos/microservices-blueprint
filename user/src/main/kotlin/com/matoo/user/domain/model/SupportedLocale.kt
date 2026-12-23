package com.matoo.user.domain.model

/** A language mail, push notifications and terms are written in; [tag] is its BCP 47 tag. */
enum class SupportedLocale(
    val tag: String,
) {
    KO("ko"),
    EN("en"),
    ;

    companion object {
        val DEFAULT = KO

        fun parseOrNull(tag: String): SupportedLocale? = entries.firstOrNull { it.tag == tag }

        /** Reads a stored tag; one this release does not know counts as [DEFAULT]. */
        fun ofStored(tag: String): SupportedLocale = parseOrNull(tag) ?: DEFAULT
    }
}
