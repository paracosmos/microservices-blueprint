package com.matoo.board.adapter.out.persistence.outbox

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import jakarta.persistence.Table
import jakarta.persistence.Transient
import org.springframework.data.domain.Persistable
import java.time.Instant

@Entity
@Table(name = "outbox_events")
class OutboxEventEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    private val id: String,
    @Column(name = "event_type", nullable = false, length = 100)
    val eventType: String,
    @Column(name = "body", columnDefinition = "TEXT", nullable = false)
    val body: String,
    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant,
    @Column(name = "published_at")
    var publishedAt: Instant? = null,
) : Persistable<String> {
    // Rows are only ever inserted through save(), so it persists without a SELECT first.
    @Transient
    private var isNewRow: Boolean = true

    override fun getId(): String = id

    override fun isNew(): Boolean = isNewRow

    @PostLoad
    @PostPersist
    fun markNotNew() {
        isNewRow = false
    }
}
