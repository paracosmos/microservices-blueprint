package com.matoo.user.application.port.`in`

import com.matoo.user.application.model.CommentNotificationCommand

fun interface CommentNotificationUseCase {
    /**
     * Takes a comment-created event and notifies the post author (email + web push).
     *
     * @return whether the event listener acks; false asks for a redelivery. Unprocessable events and send failures
     *   are logged and return true: the comment is already claimed as notified, so a redelivery would not send again.
     */
    suspend fun notify(command: CommentNotificationCommand): Boolean
}
