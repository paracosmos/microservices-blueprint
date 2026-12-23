package com.matoo.user.adapter.out.persistence.terms

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import java.io.Serializable
import java.time.Instant

data class TermsTranslationId(
    val termsId: String = "",
    val locale: String = "",
) : Serializable {
    private companion object {
        const val serialVersionUID = 1L
    }
}

/** A terms version in another language, inserted once by an administrator and never updated. */
@Entity
@Immutable
@IdClass(TermsTranslationId::class)
@Table(name = "terms_translations")
class TermsTranslationEntity(
    @Id
    @Column(name = "terms_id", length = 36, nullable = false)
    val termsId: String,
    @Id
    @Column(name = "locale", length = 10, nullable = false)
    val locale: String,
    @Column(name = "title", length = 200, nullable = false)
    val title: String,
    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    val content: String,
    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,
)
