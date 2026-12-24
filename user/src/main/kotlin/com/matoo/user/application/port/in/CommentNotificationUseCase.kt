package com.matoo.user.application.port.`in`

import com.matoo.user.application.model.CommentNotificationCommand

fun interface CommentNotificationUseCase {
    /**
     * Takes a comment-created event, keeps a notification for the post author and tells them (email + web push).
     *
     * @return whether the event listener acks; false asks for a redelivery. Unprocessable events and send failures
     *   are logged and return true: the comment is already claimed as notified, so a redelivery would not send again.
     *   A notification that cannot be kept throws before the claim, which also asks for a redelivery.
     */
    suspend fun notify(command: CommentNotificationCommand): Boolean
}
