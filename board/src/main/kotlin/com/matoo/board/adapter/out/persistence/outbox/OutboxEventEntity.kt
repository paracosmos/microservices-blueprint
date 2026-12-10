package com.matoo.board.adapter.out.persistence.outbox

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "outbox_events")
class OutboxEventEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val id: String,
    @Column(name = "event_type", nullable = false, length = 100)
    val eventType: String,
    @Column(name = "body", columnDefinition = "TEXT", nullable = false)
    val body: String,
    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant,
    @Column(name = "published_at")
    var publishedAt: Instant? = null,
)
