package com.matoo.core.support.query

import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus

/** Text to search for: trimmed, 1 to [MAX_CHARS] characters. */
@JvmInline
value class SearchText private constructor(
    val value: String,
) {
    companion object {
        const val MAX_CHARS = 100

        fun parse(raw: String): SearchText {
            val text = raw.trim()
            requireStatus(text.codePointCount(0, text.length) in 1..MAX_CHARS, ErrorCode.BAD_REQUEST) {
                "q must be 1 to $MAX_CHARS characters"
            }
            return SearchText(text)
        }
    }
}
