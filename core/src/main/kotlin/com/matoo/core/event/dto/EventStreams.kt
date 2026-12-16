package com.matoo.core.event.dto

/** Stream names and the entry field that holds the envelope, shared by publishers and consumers. */
object EventStreams {
    /** Every event board publishes; consumers pick by event type. */
    const val BOARD_EVENTS = "board.events"

    /** Every event user publishes; consumers pick by event type. */
    const val USER_EVENTS = "user.events"

    /** The stream entry field with the envelope JSON. */
    const val FIELD = "event"

    /** The dead-letter entry field with the reason the event was rejected. */
    const val ERROR_FIELD = "error"

    /** Approximate cap on a dead-letter stream's length. */
    const val DEAD_LETTER_MAX_LEN = 10_000L

    /** Where a consumer moves an event it can never process. */
    fun deadLetter(stream: String) = "$stream.dlq"
}
