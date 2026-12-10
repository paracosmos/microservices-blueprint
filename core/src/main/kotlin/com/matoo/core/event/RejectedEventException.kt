package com.matoo.core.event

/** An event that can never be processed: the consumer moves it to the dead-letter stream. */
class RejectedEventException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
