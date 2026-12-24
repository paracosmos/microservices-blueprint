package com.matoo.user.support

import com.matoo.user.application.port.out.NotificationPort
import com.matoo.user.domain.model.notification.Notification
import java.time.Instant

/** Notifications in memory; [down] makes storing fail. */
class InMemoryNotifications : NotificationPort {
    private val rows = linkedMapOf<String, Notification>()
    var down = false

    override fun insertIfAbsent(notification: Notification) {
        check(!down) { "database down" }
        rows.putIfAbsent(notification.id, notification)
    }

    override fun latest(
        userId: String,
        limit: Int,
    ): List<Notification> =
        rows.values
            .filter { it.userId == userId }
            .sortedByDescending { it.createdAt }
            .take(limit)

    override fun markRead(
        userId: String,
        ids: Collection<String>,
        at: Instant,
    ) {
        rows.replaceAll { id, n -> if (n.userId == userId && id in ids && n.readAt == null) n.copy(readAt = at) else n }
    }
}
