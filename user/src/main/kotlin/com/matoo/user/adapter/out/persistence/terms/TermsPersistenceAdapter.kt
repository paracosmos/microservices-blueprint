package com.matoo.user.adapter.out.persistence.terms

import com.matoo.user.application.port.out.TermsQueryPort
import com.matoo.user.domain.model.terms.TermType
import com.matoo.user.domain.model.terms.Terms
import org.springframework.stereotype.Component

@Component
class TermsPersistenceAdapter(
    private val termsJpaRepository: TermsJpaRepository,
) : TermsQueryPort {
    override fun findLatestByType(type: TermType): Terms? =
        termsJpaRepository.findFirstByTypeOrderByCreatedAtDesc(type)?.let(TermsMapper::toDomain)

    override fun findAllByType(type: TermType): List<Terms> =
        termsJpaRepository.findAllByTypeOrderByCreatedAtDesc(type).map(TermsMapper::toDomain)

    override fun findLatestByTypes(types: List<TermType>): Map<TermType, Terms> =
        // TermType is a small enum, so reading only the latest row per type is the most efficient.
        // (Loading the whole history with an IN query and discarding it gets slower as versions pile up.)
        types
            .distinct()
            .mapNotNull { type ->
                termsJpaRepository
                    .findFirstByTypeOrderByCreatedAtDesc(type)
                    ?.let { type to TermsMapper.toDomain(it) }
            }.toMap()
}
