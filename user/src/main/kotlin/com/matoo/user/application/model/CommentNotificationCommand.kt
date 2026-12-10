package com.matoo.user.application.model

/**
 * Command that carries a CommentCreatedEvent to the consumer use case.
 * The adapter (listener handler) maps the event to this command.
 *
 * postAuthorId/postTitle/content can be missing in old-schema events, so they are nullable.
 */
data class CommentNotificationCommand(
    val commentId: String,
    val postId: String,
    val commenterId: String,
    val postAuthorId: String?,
    val postTitle: String?,
    val content: String?,
)
