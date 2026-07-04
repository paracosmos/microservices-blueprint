package com.matoo.core.support.exception

class DomainException(
    val errorCode: ErrorCode,
    override val message: String? = null,
) : RuntimeException(message)
