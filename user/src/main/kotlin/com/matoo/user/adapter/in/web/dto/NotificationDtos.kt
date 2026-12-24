package com.matoo.user.adapter.`in`.web.dto

import com.matoo.user.domain.model.notification.Notification
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

data class NotificationResponse(
    val id: String,
    val kind: String,
    val payload: Map<String, String>,
    val createdAt: Instant,
    /** When the member first read it; null while unread. */
    val readAt: Instant?,
) {
    companion object {
        fun from(n: Notification) = NotificationResponse(n.id, n.kind, n.payload, n.createdAt, n.readAt)
    }
}

data class ReadNotificationsRequest(
    @field:Schema(description = "1 to 50 ids; ids that are unknown or already read are ignored")
    val ids: List<String>,
)
