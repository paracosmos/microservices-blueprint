package com.matoo.user.adapter.out.persistence.avatar

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** A member's uploaded photo; [userId] names the member without a constraint. */
@Entity
@Table(name = "user_avatars")
class UserAvatarEntity(
    @Id
    @Column(name = "user_id", nullable = false, length = 36)
    var userId: String,
    @Column(name = "url", nullable = false, length = 2048)
    var url: String,
    /** False while the file may not be stored. */
    @Column(name = "ready", nullable = false)
    var ready: Boolean,
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant,
    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant,
)
