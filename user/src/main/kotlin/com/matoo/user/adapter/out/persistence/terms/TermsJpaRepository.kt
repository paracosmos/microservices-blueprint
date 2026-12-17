package com.matoo.user.adapter.out.persistence.terms

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface TermsJpaRepository : JpaRepository<TermsEntity, String> {
    fun findAllByEffectiveAtLessThanEqualOrderByEffectiveAtDesc(now: Instant): List<TermsEntity>

    fun findAllByKindOrderByEffectiveAtDesc(kind: String): List<TermsEntity>

    fun findAllByKind(
        kind: String,
        pageable: Pageable,
    ): Page<TermsEntity>
}

interface TermsConsentJpaRepository : JpaRepository<TermsConsentEntity, String> {
    fun findAllByUserIdAndTermsIdInOrderBySeqDesc(
        userId: String,
        termsIds: Collection<String>,
    ): List<TermsConsentEntity>

    fun findAllByUserIdOrderBySeqDesc(
        userId: String,
        pageable: Pageable,
    ): List<TermsConsentEntity>

    fun countByUserId(userId: String): Long

    @Query("select coalesce(max(c.seq), 0) from TermsConsentEntity c where c.userId = :userId")
    fun lastSeq(userId: String): Long
}
