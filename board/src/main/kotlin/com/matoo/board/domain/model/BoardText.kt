package com.matoo.board.domain.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/** Length rules for board text, counted in Unicode code points after trimming (same limits as the Rust service). */
object BoardText {
    const val TITLE_MAX = 200
    const val CONTENT_MAX = 20_000
    const val COMMENT_MAX = 2_000

    fun title(raw: String): String = check(raw, TITLE_MAX, "title")

    fun content(raw: String): String = check(raw, CONTENT_MAX, "content")

    fun comment(raw: String): String = check(raw, COMMENT_MAX, "comment")

    private fun check(
        raw: String,
        max: Int,
        field: String,
    ): String {
        val v = raw.trim()
        val len = v.codePointCount(0, v.length)
        if (len !in 1..max) throw DomainException(ErrorCode.BAD_REQUEST, "$field must be 1 to $max characters")
        return v
    }
}
