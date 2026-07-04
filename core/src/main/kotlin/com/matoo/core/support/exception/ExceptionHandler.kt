package com.matoo.core.support.exception

fun <T : Any> T?.orNotFound(message: String? = null): T =
    this ?: throw DomainException(ErrorCode.NOT_FOUND, message ?: "Not Found")

inline fun requireStatus(
    condition: Boolean,
    errorCode: ErrorCode,
    reason: () -> String? = { null }
) {
    if (!condition) {
        throw DomainException(errorCode, reason())
    }
}
