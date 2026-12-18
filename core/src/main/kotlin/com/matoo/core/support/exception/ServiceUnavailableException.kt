package com.matoo.core.support.exception

/** 503 with `Retry-After` (RFC 9110 section 10.2.3): a dependency refuses calls for [retryAfterSecs]. */
class ServiceUnavailableException(
    val retryAfterSecs: Long,
    override val message: String? = null,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
