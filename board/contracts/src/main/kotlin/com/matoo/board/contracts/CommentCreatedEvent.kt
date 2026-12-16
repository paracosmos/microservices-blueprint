package com.matoo.board.contracts

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.matoo.core.event.dto.EventDto

/** Ids only (data minimization); consumers look up what they show. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class CommentCreatedEvent(
    val postId: String,
    val commentId: String,
    /** The post author, who receives the notification. */
    val postAuthorId: String,
    val commenterId: String,
) : EventDto
