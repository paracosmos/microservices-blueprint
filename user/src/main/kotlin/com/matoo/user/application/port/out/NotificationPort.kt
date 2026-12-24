package com.matoo.user.application.port.out

import com.matoo.user.domain.model.notification.Notification
import java.time.Instant

interface NotificationPort {
    /** Stores it unless one with the same id exists. */
    fun insertIfAbsent(notification: Notification)

    /** The member's latest, newest first. */
    fun latest(
        userId: String,
        limit: Int,
    ): List<Notification>

    /** Marks the member's unread ones among [ids] as read; other ids are ignored. */
    fun markRead(
        userId: String,
        ids: Collection<String>,
        at: Instant,
    )
}
