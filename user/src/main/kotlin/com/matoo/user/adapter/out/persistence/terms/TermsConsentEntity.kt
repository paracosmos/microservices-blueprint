package com.matoo.user.adapter.out.persistence.terms

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.Immutable
import java.time.Instant

/** One consent history entry, inserted once; the unique (user_id, seq) turns a concurrent answer into a conflict. */
@Entity
@Immutable
@Table(name = "terms_consents", uniqueConstraints = [UniqueConstraint(columnNames = ["user_id", "seq"])])
class TermsConsentEntity(
    @Id
    @Column(name = "id", length = 36, nullable = false)
    val id: String,
    @Column(name = "user_id", length = 36, nullable = false)
    val userId: String,
    @Column(name = "seq", nullable = false)
    val seq: Long,
    @Column(name = "terms_id", length = 36, nullable = false)
    val termsId: String,
    @Column(name = "action", length = 10, nullable = false)
    val action: String,
    @Column(name = "occurred_at", nullable = false)
    val occurredAt: Instant,
    /** Language of the text the member saw; null means the original. */
    @Column(name = "locale", length = 10)
    val locale: String?,
)
