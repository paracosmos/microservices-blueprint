package com.matoo.core.event.dto

/** Event types that user consumes. */
enum class UserEventTopic(
    override val value: String,
) : EventTopic {
    COMMENT_CREATED("board.comment.created"),
}

/** Stream names and the entry field that holds the envelope, shared by publishers and consumers. */
object EventStreams {
    /** Every event board publishes; consumers pick by event type. */
    const val BOARD_EVENTS = "board.events"

    /** The stream entry field with the envelope JSON. */
    const val FIELD = "event"

    /** Where a consumer moves an event it can never process. */
    fun deadLetter(stream: String) = "$stream.dlq"
}
