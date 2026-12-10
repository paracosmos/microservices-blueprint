package com.matoo.user.application.model

/**
 * Command that carries a CommentCreatedEvent to the consumer use case.
 * postAuthorId can be missing in events from before it was added, so it is nullable.
 */
data class CommentNotificationCommand(
    val commentId: String,
    val postId: String,
    val commenterId: String,
    val postAuthorId: String?,
)
