package com.matoo.user.adapter.out.persistence.terms

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.Immutable
import java.time.Instant

/** A published terms version; operators insert rows with SQL and never update them. */
@Entity
@Immutable
@Table(
    name = "terms",
    uniqueConstraints = [UniqueConstraint(columnNames = ["kind", "version"]), UniqueConstraint(columnNames = ["kind", "effective_at"])],
)
class TermsEntity(
    @Id
    @Column(name = "id", length = 36, nullable = false)
    val id: String,
    @Column(name = "kind", length = 20, nullable = false)
    val kind: String,
    @Column(name = "version", length = 20, nullable = false)
    val version: String,
    @Column(name = "title", length = 200, nullable = false)
    val title: String,
    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    val content: String,
    @Column(name = "content_url", length = 500)
    val contentUrl: String?,
    @Column(name = "required", nullable = false)
    val required: Boolean,
    @Column(name = "effective_at", nullable = false)
    val effectiveAt: Instant,
    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,
)
