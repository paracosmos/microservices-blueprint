package com.matoo.core.support.exception

// Standard HTTP status codes are self-documenting; a named constant per code adds no clarity.
@Suppress("MagicNumber")
enum class ErrorCode(
    val status: Int,
) {
    BAD_REQUEST(400),
    UNAUTHORIZED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    CONFLICT(409),
    PAYLOAD_TOO_LARGE(413),
    UNSUPPORTED_MEDIA_TYPE(415),
    SERVICE_UNAVAILABLE(503),
}
