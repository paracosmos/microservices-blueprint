package com.matoo.user.support

import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.user.application.model.ConsentEntry
import com.matoo.user.application.model.PublishedTerms
import com.matoo.user.application.model.TermsTranslation
import com.matoo.user.application.port.out.TermsPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms
import com.matoo.user.domain.model.terms.TermsKind
import java.time.Instant

/** In-memory terms and consent history. */
class RecordingTermsPort(
    private val terms: List<Terms> = emptyList(),
    private val translations: List<TermsTranslation> = emptyList(),
) : TermsPort {
    val log = mutableListOf<Pair<String, ConsentRecord>>()

    /** Terms id and language of each entry of [log]. */
    val readIn = mutableListOf<Pair<String, SupportedLocale>>()

    private fun List<Terms>.translated(locale: SupportedLocale) =
        map { t ->
            translations
                .firstOrNull { it.termsId == t.id && it.locale == locale }
                ?.let { t.copy(title = it.title, content = it.content, locale = locale) } ?: t
        }

    override fun inEffect(
        now: Instant,
        locale: SupportedLocale,
    ): List<Terms> =
        terms
            .filter { !it.effectiveAt.isAfter(now) }
            .sortedByDescending { it.effectiveAt }
            .distinctBy { it.kind }
            .translated(locale)

    override fun versions(
        kind: TermsKind,
        locale: SupportedLocale,
    ): List<Terms> = terms.filter { it.kind == kind }.sortedByDescending { it.effectiveAt }.translated(locale)

    override fun exists(termsId: String): Boolean = error("tested with the database")

    override fun hasTranslation(
        termsId: String,
        locale: SupportedLocale,
    ): Boolean = error("tested with the database")

    override fun insertTranslation(new: TermsTranslation): Unit = error("tested with the database")

    override fun page(
        kind: TermsKind?,
        page: PageQuery,
    ): Page<PublishedTerms> = error("tested with the database")

    override fun insert(new: PublishedTerms): Unit = error("tested with the database")

    override fun latestConsents(
        userId: String,
        termsIds: Collection<String>,
    ): List<ConsentRecord> =
        log
            .asReversed()
            .filter { (u, r) -> u == userId && r.termsId in termsIds }
            .map { it.second }
            .distinctBy { it.termsId }

    override fun history(
        userId: String,
        page: PageQuery,
    ): Pair<List<ConsentRecord>, Long> {
        val all = log.asReversed().filter { it.first == userId }.map { it.second }
        return all.drop(page.offset.toInt()).take(page.limit) to all.size.toLong()
    }

    override fun lastSeq(userId: String): Long = log.count { it.first == userId }.toLong()

    override fun append(
        userId: String,
        lastSeq: Long,
        entries: List<ConsentEntry>,
        at: Instant,
    ) {
        check(lastSeq == lastSeq(userId)) { "seq taken" }
        entries.forEach { (id, action, locale) ->
            log += userId to ConsentRecord(id, action, at)
            readIn += id to locale
        }
    }
}
