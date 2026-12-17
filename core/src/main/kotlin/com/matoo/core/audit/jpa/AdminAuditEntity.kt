package com.matoo.core.audit.jpa

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import jakarta.persistence.Table
import jakarta.persistence.Transient
import org.hibernate.annotations.Immutable
import org.springframework.data.domain.Persistable
import java.time.Instant

@Entity
@Immutable
@Table(name = "admin_audit_log")
class AdminAuditEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    private val id: String,
    @Column(name = "actor_id", nullable = false, length = 36)
    val actorId: String,
    @Column(name = "action", nullable = false, length = 50)
    val action: String,
    @Column(name = "target_type", nullable = false, length = 30)
    val targetType: String,
    @Column(name = "target_id", nullable = false, length = 36)
    val targetId: String,
    // A JSON object.
    @Column(name = "detail", columnDefinition = "TEXT", nullable = false)
    val detail: String,
    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,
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
