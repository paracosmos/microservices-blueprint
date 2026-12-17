package com.matoo.user.adapter.out.persistence.terms

import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.util.CoreUtil
import com.matoo.user.application.model.PublishedTerms
import com.matoo.user.application.port.out.TermsPort
import com.matoo.user.domain.model.terms.ConsentAction
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms
import com.matoo.user.domain.model.terms.TermsKind
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class TermsPersistenceAdapter(
    private val terms: TermsJpaRepository,
    private val consents: TermsConsentJpaRepository,
) : TermsPort {
    override fun inEffect(now: Instant): List<Terms> =
        terms
            .findAllByEffectiveAtLessThanEqualOrderByEffectiveAtDesc(now)
            .distinctBy { it.kind }
            .map(::toDomain)

    override fun versions(kind: TermsKind): List<Terms> = terms.findAllByKindOrderByEffectiveAtDesc(kind.name).map(::toDomain)

    override fun page(
        kind: TermsKind?,
        page: PageQuery,
    ): Page<PublishedTerms> {
        val newest = PageRequest.of(page.page, page.size, Sort.by(Sort.Direction.DESC, "effectiveAt", "id"))
        val found = if (kind == null) terms.findAll(newest) else terms.findAllByKind(kind.name, newest)
        return Page(found.content.map { PublishedTerms(toDomain(it), it.createdAt) }, page, found.totalElements)
    }

    override fun insert(new: PublishedTerms) {
        val t = new.terms
        terms.saveAndFlush(
            TermsEntity(t.id, t.kind.name, t.version, t.title, t.content, t.contentUrl, t.required, t.effectiveAt, new.createdAt),
        )
    }

    override fun latestConsents(
        userId: String,
        termsIds: Collection<String>,
    ): List<ConsentRecord> =
        if (termsIds.isEmpty()) {
            emptyList()
        } else {
            consents
                .findAllByUserIdAndTermsIdInOrderBySeqDesc(userId, termsIds)
                .distinctBy { it.termsId }
                .map(::toDomain)
        }

    override fun history(
        userId: String,
        page: PageQuery,
    ): Pair<List<ConsentRecord>, Long> =
        consents.findAllByUserIdOrderBySeqDesc(userId, PageRequest.of(page.page, page.size)).map(::toDomain) to
            consents.countByUserId(userId)

    override fun lastSeq(userId: String): Long = consents.lastSeq(userId)

    override fun append(
        userId: String,
        lastSeq: Long,
        entries: List<Pair<String, ConsentAction>>,
        at: Instant,
    ) {
        consents.saveAllAndFlush(
            entries.mapIndexed { i, (termsId, action) ->
                TermsConsentEntity(
                    id = CoreUtil.generateId(),
                    userId = userId,
                    seq = lastSeq + i + 1,
                    termsId = termsId,
                    action = action.value,
                    occurredAt = at,
                )
            },
        )
    }

    private fun toDomain(e: TermsEntity) =
        Terms(
            id = e.id,
            kind = TermsKind.valueOf(e.kind),
            version = e.version,
            title = e.title,
            content = e.content,
            contentUrl = e.contentUrl,
            required = e.required,
            effectiveAt = e.effectiveAt,
        )

    private fun toDomain(e: TermsConsentEntity) =
        ConsentRecord(termsId = e.termsId, action = ConsentAction.parse(e.action), occurredAt = e.occurredAt)
}
