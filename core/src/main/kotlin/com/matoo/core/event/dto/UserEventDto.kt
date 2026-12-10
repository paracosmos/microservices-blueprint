package com.matoo.core.event.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

interface UserEventDto : EventDto

/** Ids only (data minimization); consumers look up what they show. Older events may carry extra fields. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class CommentCreatedEvent(
    val commentId: String,
    val postId: String,
    // Comment author (commenter).
    val userId: String,
    // Notification receiver (post author); null in events from before it was added.
    val postAuthorId: String? = null,
) : UserEventDto
