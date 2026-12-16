package com.matoo.core.support.exception

/** 423 with `Retry-After`: refused for now, whatever the request says. */
class LockedException(
    val retryAfterSecs: Long,
    override val message: String? = null,
) : RuntimeException(message)
