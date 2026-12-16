package com.matoo.core.event.dto

/** Event types that user consumes. */
enum class UserEventTopic(
    override val value: String,
) : EventTopic {
    COMMENT_CREATED("board.comment.created"),
}
