package com.matoo.core.event.dto

/** Event types that board publishes on [EventStreams.BOARD_EVENTS] for its own search index and for user. */
enum class BoardEventTopic(
    override val value: String,
) : EventTopic {
    POST_CHANGED("board.post.changed"),
}
