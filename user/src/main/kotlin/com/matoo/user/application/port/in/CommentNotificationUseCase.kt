package com.matoo.user.application.port.`in`

import com.matoo.user.application.model.CommentNotificationCommand

fun interface CommentNotificationUseCase {
    /**
     * Takes a comment-created event and notifies the post author (email + web push).
     *
     * @return whether the event listener acks. The Redis Streams listener has no reclaim (XCLAIM/XAUTOCLAIM),
     *   so false does not retry; it piles up in the PEL forever (a leak). So unprocessable events and send failures
     *   are logged and return true to clear the PEL (no unbounded retention).
     */
    suspend fun notify(command: CommentNotificationCommand): Boolean
}
