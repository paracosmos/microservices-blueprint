package com.matoo.user.application.service

import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditPort
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.PublishedTerms
import com.matoo.user.application.model.TermsDraft
import com.matoo.user.application.model.TermsTranslation
import com.matoo.user.application.model.TranslationDraft
import com.matoo.user.application.model.requireActingAdmin
import com.matoo.user.application.port.`in`.AdminTermsUseCase
import com.matoo.user.application.port.out.AdminMemberPort
import com.matoo.user.application.port.out.TermsPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.terms.Terms
import com.matoo.user.domain.model.terms.TermsKind
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class AdminTermsApplicationService(
    private val termsPort: TermsPort,
    private val members: AdminMemberPort,
    private val auditPort: AuditPort,
    private val txExecutor: TxExecutor,
    private val clock: Clock = Clock.systemUTC(),
) : AdminTermsUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    override suspend fun published(
        actorId: IdType,
        kind: TermsKind?,
        page: PageQuery,
    ): Page<PublishedTerms> =
        txExecutor.readTx {
            members.find(actorId).requireActingAdmin()
            termsPort.page(kind, page)
        }

    override suspend fun publish(
        actorId: IdType,
        draft: TermsDraft,
    ): PublishedTerms {
        val new = draft.check(clock.instant())
        val terms = new.terms
        try {
            txExecutor.tx {
                members.lock(setOf(actorId)).firstOrNull().requireActingAdmin()
                termsPort.insert(new)
                val detail = mapOf("kind" to terms.kind.name, "version" to terms.version)
                auditPort.append(AuditEntry(actorId, "terms.publish", terms.id, detail, createdAt = new.createdAt))
            }
        } catch (e: DataIntegrityViolationException) {
            refuseTaken(terms)
            throw e
        }
        log.info("terms version published: admin_id={} terms_id={}", actorId, terms.id)
        return new
    }

    override suspend fun translate(
        actorId: IdType,
        termsId: String,
        draft: TranslationDraft,
    ): TermsTranslation {
        val new = draft.check(termsId, clock.instant())
        try {
            txExecutor.tx {
                members.lock(setOf(actorId)).firstOrNull().requireActingAdmin()
                if (!termsPort.exists(termsId)) throw DomainException(ErrorCode.NOT_FOUND)
                termsPort.insertTranslation(new)
                val detail = mapOf("locale" to new.locale.tag)
                auditPort.append(AuditEntry(actorId, "terms.translate", termsId, detail, createdAt = new.createdAt))
            }
        } catch (e: DataIntegrityViolationException) {
            val taken = txExecutor.readTx { termsPort.hasTranslation(termsId, new.locale) }
            if (taken) throw DomainException(ErrorCode.CONFLICT, "this translation already exists", e)
            throw e
        }
        log.info("terms translation added: admin_id={} terms_id={} locale={}", actorId, termsId, new.locale.tag)
        return new
    }

    /** Read in a transaction of its own: the failed one cannot answer any more. */
    private suspend fun refuseTaken(terms: Terms) {
        val versions = txExecutor.readTx { termsPort.versions(terms.kind, SupportedLocale.DEFAULT) }
        requireStatus(versions.none { it.version == terms.version }, ErrorCode.CONFLICT) { "this version already exists" }
        requireStatus(versions.none { it.effectiveAt == terms.effectiveAt }, ErrorCode.CONFLICT) {
            "another version takes effect at that time"
        }
    }
}
