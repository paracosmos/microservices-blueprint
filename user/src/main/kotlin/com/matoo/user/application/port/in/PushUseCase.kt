package com.matoo.user.application.port.`in`

import com.matoo.user.application.model.PushNotice
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.domain.model.SupportedLocale

interface PushUseCase {
    suspend fun subscribe(
        userId: String,
        command: PushSubscribeCommand,
    )

    suspend fun unsubscribe(
        userId: String,
        endpoint: String,
    )

    /**
     * Sends `{"title","body","url"?}` with the text [notice] writes in the member's language; [url] is a path on the web
     * origin the notification opens.
     */
    suspend fun sendToUser(
        userId: String,
        url: String? = null,
        notice: (SupportedLocale) -> PushNotice,
    )
}
