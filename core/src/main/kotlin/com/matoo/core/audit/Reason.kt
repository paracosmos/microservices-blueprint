package com.matoo.core.audit

import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus

/** Why an administrator makes a change: trimmed, 1 to [MAX_CHARS] characters. */
@JvmInline
value class Reason private constructor(
    val value: String,
) {
    companion object {
        const val MAX_CHARS = 500

        fun parse(raw: String): Reason {
            val reason = raw.trim()
            requireStatus(reason.codePointCount(0, reason.length) in 1..MAX_CHARS, ErrorCode.BAD_REQUEST) {
                "reason must be 1 to $MAX_CHARS characters"
            }
            return Reason(reason)
        }
    }
}
