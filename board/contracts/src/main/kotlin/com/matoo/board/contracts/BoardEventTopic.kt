package com.matoo.board.contracts

import com.matoo.core.event.dto.EventTopic

/** Event types that board publishes on [BoardEvents.STREAM]. */
enum class BoardEventTopic(
    override val value: String,
) : EventTopic {
    /** Payload: [CommentCreatedEvent]. */
    COMMENT_CREATED("board.comment.created"),

    /** Payload: [PostChangedEvent]. */
    POST_CHANGED("board.post.changed"),
}
