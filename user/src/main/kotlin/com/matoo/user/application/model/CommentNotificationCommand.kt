package com.matoo.user.application.model

/** Command that carries a CommentCreatedEvent to the consumer use case. */
data class CommentNotificationCommand(
    val commentId: String,
    val postId: String,
    val commenterId: String,
    val postAuthorId: String,
)
