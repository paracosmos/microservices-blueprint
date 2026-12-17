package com.matoo.core.support.query

/** Patterns for `lower(column) like :pattern escape '!'`. */
object LikePattern {
    /** Matches text that contains [text] as it is written, ignoring case. */
    fun containing(text: SearchText): String =
        buildString {
            append('%')
            for (c in text.value.lowercase()) {
                if (c == '!' || c == '%' || c == '_') append('!')
                append(c)
            }
            append('%')
        }
}
