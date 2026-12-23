package com.matoo.user.adapter.out.persistence.terms

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface TermsJpaRepository : JpaRepository<TermsEntity, String> {
    fun findAllByEffectiveAtLessThanEqualOrderByEffectiveAtDesc(now: Instant): List<TermsEntity>

    fun findAllByKindOrderByEffectiveAtDesc(kind: String): List<TermsEntity>

    fun findAllByKind(
        kind: String,
        pageable: Pageable,
    ): Page<TermsEntity>
}

interface TermsTranslationJpaRepository : JpaRepository<TermsTranslationEntity, TermsTranslationId> {
    fun findAllByTermsIdInAndLocale(
        termsIds: Collection<String>,
        locale: String,
    ): List<TermsTranslationEntity>

    /** The languages each version is translated into, without the texts. */
    @Query(
        "select new com.matoo.user.adapter.out.persistence.terms.TermsTranslationId(t.termsId, t.locale) " +
            "from TermsTranslationEntity t where t.termsId in :termsIds order by t.locale",
    )
    fun languages(
        @Param("termsIds") termsIds: Collection<String>,
    ): List<TermsTranslationId>

    // save() would read an existing row and skip the insert, so a taken key would pass unnoticed.
    @Modifying
    @Query(
        value =
            "insert into terms_translations (terms_id, locale, title, content, created_at) " +
                "values (:termsId, :locale, :title, :content, :createdAt)",
        nativeQuery = true,
    )
    fun insert(
        @Param("termsId") termsId: String,
        @Param("locale") locale: String,
        @Param("title") title: String,
        @Param("content") content: String,
        @Param("createdAt") createdAt: Instant,
    ): Int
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
