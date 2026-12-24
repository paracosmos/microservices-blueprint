package com.matoo.user.domain.model.notification

import java.time.Instant

/** A notification shown to a member. */
data class Notification(
    /** Id of what caused it, so the same cause is stored once. */
    val id: String,
    val userId: String,
    val kind: String,
    val payload: Map<String, String>,
    val createdAt: Instant,
    /** When the member first read it; null while unread. */
    val readAt: Instant? = null,
) {
    companion object {
        const val COMMENT_ON_POST = "COMMENT_ON_POST"
    }
}
