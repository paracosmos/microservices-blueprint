package com.matoo.user.application.port.`in`

import com.matoo.user.application.model.PushSubscribeCommand

interface PushUseCase {
    suspend fun subscribe(
        userId: String,
        command: PushSubscribeCommand,
    )

    suspend fun unsubscribe(
        userId: String,
        endpoint: String,
    )

    /** Sends `{"title","body","url"?}`; [url] is a path on the web origin the notification opens. */
    suspend fun sendToUser(
        userId: String,
        title: String,
        body: String,
        url: String? = null,
    )
}
