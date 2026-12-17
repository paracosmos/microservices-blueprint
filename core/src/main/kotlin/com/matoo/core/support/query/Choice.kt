package com.matoo.core.support.query

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/** The value that [raw] of query parameter [param] names; null when absent or empty, 400 for a name not in [choices]. */
fun <T : Any> oneOf(
    param: String,
    raw: String?,
    choices: Map<String, T>,
): T? {
    if (raw.isNullOrEmpty()) return null
    return choices[raw]
        ?: throw DomainException(ErrorCode.BAD_REQUEST, "$param must be one of: ${choices.keys.joinToString()}")
}
