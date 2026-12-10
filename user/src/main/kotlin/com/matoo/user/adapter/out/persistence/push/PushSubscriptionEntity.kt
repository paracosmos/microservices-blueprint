package com.matoo.user.adapter.out.persistence.push

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.PrePersist
import jakarta.persistence.PreUpdate
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(
    name = "push_subscriptions",
)
class PushSubscriptionEntity(
    @Id
    @Column(name = "id", length = 36)
    var pushSubscriptionId: String,
    @Column(name = "user_id", nullable = false, length = 36)
    var userId: String,
    @Column(name = "endpoint", nullable = false, length = 500)
    var endpoint: String,
    @Column(name = "p256dh", nullable = false, length = 255)
    var p256dh: String,
    @Column(name = "auth", nullable = false, length = 255)
    var auth: String,
    @Column(name = "active", nullable = false)
    var active: Boolean = true,
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant? = null,
    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant? = null,
) {
    @PrePersist
    fun onCreate() {
        val now = Instant.now()
        createdAt = now
        updatedAt = now
    }

    @PreUpdate
    fun onUpdate() {
        updatedAt = Instant.now()
    }

    /** Marks a resubscribe as the latest even when no column changes. */
    fun touched() {
        updatedAt = Instant.now()
    }

    fun deactivate() {
        this.active = false
    }

    fun touch(
        p256dh: String,
        auth: String,
    ) {
        this.p256dh = p256dh
        this.auth = auth
    }
}
