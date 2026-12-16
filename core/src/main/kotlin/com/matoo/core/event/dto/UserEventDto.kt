package com.matoo.core.event.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

interface UserEventDto : EventDto

/** Ids only (data minimization); consumers look up what they show. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class CommentCreatedEvent(
    val postId: String,
    val commentId: String,
    /** The post author, who receives the notification. */
    val postAuthorId: String,
    val commenterId: String,
) : UserEventDto
