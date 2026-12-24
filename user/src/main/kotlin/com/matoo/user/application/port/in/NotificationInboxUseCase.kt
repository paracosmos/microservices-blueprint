package com.matoo.user.application.port.`in`

import com.matoo.user.domain.model.notification.Notification

interface NotificationInboxUseCase {
    /** The member's latest 50, newest first. */
    suspend fun latest(userId: String): List<Notification>

    /** Marks 1 to 50 of the member's notifications as read; ids that are unknown or already read are ignored. */
    suspend fun markRead(
        userId: String,
        ids: List<String>,
    )
}
