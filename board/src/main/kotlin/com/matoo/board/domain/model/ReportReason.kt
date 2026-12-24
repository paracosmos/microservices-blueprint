package com.matoo.board.domain.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/** Why a member reports a post. */
enum class ReportReason(
    val value: String,
) {
    SPAM("spam"),
    ABUSE("abuse"),
    SEXUAL("sexual"),
    PRIVACY("privacy"),
    ILLEGAL("illegal"),
    OTHER("other"),
    ;

    companion object {
        fun parse(raw: String): ReportReason =
            entries.firstOrNull { it.value == raw }
                ?: throw DomainException(ErrorCode.BAD_REQUEST, "reason must be one of: ${entries.joinToString { it.value }}")
    }
}
