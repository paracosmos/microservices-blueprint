package com.matoo.user.adapter.`in`.event.redis.handler

import com.matoo.core.event.EventHandler
import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.user.application.model.CommentNotificationCommand
import com.matoo.user.application.port.`in`.CommentNotificationUseCase
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.stereotype.Component

/**
 * Thin adapter: maps the event to a command, delegates to the use case, and returns the result as the ack boolean.
 * The application service owns receiver resolution, the transaction and sending (the adapter opens no tx).
 */
@RegisterReflectionForBinding(EventEnvelope::class, CommentCreatedEvent::class)
@Component
class CommentCreatedHandler(
    private val commentNotificationUseCase: CommentNotificationUseCase,
) : EventHandler<CommentCreatedEvent> {
    override suspend fun handle(event: CommentCreatedEvent): Boolean =
        commentNotificationUseCase.notify(
            CommentNotificationCommand(
                commentId = event.commentId,
                postId = event.postId,
                commenterId = event.userId,
                postAuthorId = event.postAuthorId,
                postTitle = event.postTitle,
                content = event.content,
            ),
        )
}
