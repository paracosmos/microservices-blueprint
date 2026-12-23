package com.matoo.user.application.service

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.ConsentEntry
import com.matoo.user.application.model.ConsentStatus
import com.matoo.user.application.model.Consents
import com.matoo.user.application.model.SignUpConsents
import com.matoo.user.application.model.termsKind
import com.matoo.user.application.port.`in`.TermsUseCase
import com.matoo.user.application.port.out.TermsPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.terms.ConsentAction
import com.matoo.user.domain.model.terms.ConsentRecord
import com.matoo.user.domain.model.terms.Terms
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit

@Service
class TermsApplicationService(
    private val termsPort: TermsPort,
    private val userQueryPort: UserQueryPort,
    private val txExecutor: TxExecutor,
    private val clock: Clock = Clock.systemUTC(),
) : TermsUseCase {
    override suspend fun inEffect(locale: SupportedLocale): List<Terms> = txExecutor.readTx { termsPort.inEffect(now(), locale) }

    override suspend fun versions(
        kind: String,
        locale: SupportedLocale,
    ): List<Terms> {
        val parsed = termsKind(kind)
        return txExecutor.readTx { termsPort.versions(parsed, locale) }
    }

    override suspend fun signUpConsents(
        ids: List<String>,
        locale: SupportedLocale,
    ): SignUpConsents {
        unique(ids)
        val current = inEffect(locale)
        val entries =
            ids.map { id ->
                val terms = current.firstOrNull { it.id == id } ?: notInEffect(id)
                ConsentEntry(id, ConsentAction.AGREED, terms.locale)
            }
        if (current.any { it.required && it.id !in ids }) {
            throw DomainException(ErrorCode.BAD_REQUEST, "consent to every required terms in effect is needed")
        }
        return SignUpConsents(entries)
    }

    override suspend fun status(
        userId: String,
        locale: SupportedLocale,
    ): Consents = txExecutor.readTx { statusOf(userId, locale) }

    override suspend fun answer(
        userId: String,
        answers: List<Pair<String, Boolean>>,
        locale: SupportedLocale,
    ) {
        unique(answers.map { it.first })
        try {
            txExecutor.tx {
                // The entry number is read first: an answer committed after it makes the append conflict.
                val lastSeq = termsPort.lastSeq(userId)
                val status = statusOf(userId, locale)
                val entries =
                    answers.mapNotNull { (id, agree) ->
                        val item = status.items.firstOrNull { it.terms.id == id } ?: notInEffect(id)
                        when {
                            agree == item.agreed -> {
                                null
                            }

                            !agree && item.terms.required -> {
                                throw DomainException(
                                    ErrorCode.CONFLICT,
                                    "a required consent cannot be withdrawn; delete the account instead",
                                )
                            }

                            agree -> {
                                ConsentEntry(id, ConsentAction.AGREED, item.terms.locale)
                            }

                            else -> {
                                ConsentEntry(id, ConsentAction.WITHDRAWN, item.terms.locale)
                            }
                        }
                    }
                if (entries.isNotEmpty()) {
                    termsPort.append(userId, lastSeq, entries, now())
                }
            }
        } catch (e: DataIntegrityViolationException) {
            // Another answer of the same member took the same entry number.
            throw DomainException(ErrorCode.CONFLICT, "consents changed meanwhile; read them again", e)
        }
    }

    override suspend fun history(
        userId: String,
        page: PageQuery,
    ): Page<ConsentRecord> =
        txExecutor.readTx {
            requireActive(userId)
            val (items, total) = termsPort.history(userId, page)
            Page(items, page, total)
        }

    /** Runs inside a transaction block. */
    private fun statusOf(
        userId: String,
        locale: SupportedLocale,
    ): Consents {
        requireActive(userId)
        val current = termsPort.inEffect(now(), locale)
        val latest = termsPort.latestConsents(userId, current.map { it.id })
        val items = current.map { terms -> ConsentStatus(terms, latest.firstOrNull { it.termsId == terms.id }) }
        return Consents(items = items, pendingRequired = items.filter { it.terms.required && !it.agreed }.map { it.terms.id })
    }

    private fun requireActive(userId: String) {
        if (userQueryPort.findById(userId) == null) throw DomainException(ErrorCode.NOT_FOUND)
    }

    /** Whole seconds, like every stored time in both services. */
    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.SECONDS)

    companion object {
        /** Largest list of terms ids in one request; there are only a few kinds. */
        const val MAX_CONSENT_ITEMS = 16

        private fun unique(ids: List<String>) {
            if (ids.size > MAX_CONSENT_ITEMS) {
                throw DomainException(ErrorCode.BAD_REQUEST, "at most $MAX_CONSENT_ITEMS terms ids per request")
            }
            val seen = HashSet<String>()
            ids.firstOrNull { !seen.add(it) }?.let {
                throw DomainException(ErrorCode.BAD_REQUEST, "terms \"$it\" is listed more than once")
            }
        }

        private fun notInEffect(id: String): Nothing =
            throw DomainException(ErrorCode.BAD_REQUEST, "terms \"$id\" is not a version in effect")
    }
}
