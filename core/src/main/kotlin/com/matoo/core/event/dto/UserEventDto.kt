package com.matoo.core.event.dto

interface UserEventDto : EventDto

data class CommentCreatedEvent(
    val commentId: String,
    val postId: String,
    val userId: String,
    // The three fields below are nullable with a default of null for backward compatibility.
    // Deserializing an old-schema event (missing fields, left in the Redis PEL) applies the Kotlin default null.
    // postAuthorId: userId of the notification receiver (post author)
    val postAuthorId: String? = null,
    // postTitle: post title shown in the notification email subject and body
    val postTitle: String? = null,
    // content: comment text for the notification email preview
    val content: String? = null,
) : UserEventDto
