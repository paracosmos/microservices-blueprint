package com.matoo.core.support.exception

class DomainException(
    val errorCode: ErrorCode,
    override val message: String? = null,
    cause: Throwable? = null,
    /** RFC 9457 problem `type` URI, for a client that must tell two answers of one status apart; null is about:blank. */
    val type: String? = null,
) : RuntimeException(message, cause)
