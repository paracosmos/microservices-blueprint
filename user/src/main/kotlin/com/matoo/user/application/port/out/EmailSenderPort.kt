package com.matoo.user.application.port.out

import com.matoo.user.domain.model.notification.EmailMessage

fun interface EmailSenderPort {
    suspend fun send(message: EmailMessage)
}
