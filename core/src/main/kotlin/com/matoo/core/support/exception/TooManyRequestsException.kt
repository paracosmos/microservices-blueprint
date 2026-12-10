package com.matoo.core.support.exception

/** 429 with `Retry-After` (RFC 9110 section 10.2.3). */
class TooManyRequestsException(
    val retryAfterSecs: Long,
    override val message: String? = null,
) : RuntimeException(message)
