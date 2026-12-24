package com.matoo.user.adapter.out.persistence.notification

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "notifications")
class NotificationEntity(
    @Id
    @Column(name = "id", length = 36)
    var id: String,
    @Column(name = "user_id", nullable = false, length = 36)
    var userId: String,
    @Column(name = "kind", nullable = false, length = 50)
    var kind: String,
    /** JSON object; its fields depend on the kind. */
    @Column(name = "payload", nullable = false, columnDefinition = "text")
    var payload: String,
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant,
    @Column(name = "read_at")
    var readAt: Instant? = null,
)
