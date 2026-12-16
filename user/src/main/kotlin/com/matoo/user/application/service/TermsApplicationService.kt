package com.matoo.user.application.service

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.ConsentPage
import com.matoo.user.application.model.ConsentStatus
import com.matoo.user.application.model.Consents
import com.matoo.user.application.model.SignUpConsents
import com.matoo.user.application.port.`in`.TermsUseCase
import com.matoo.user.application.port.out.TermsPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.terms.ConsentAction
import com.matoo.user.domain.model.terms.Terms
import com.matoo.user.domain.model.terms.TermsKind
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
    override suspend fun inEffect(): List<Terms> = txExecutor.readTx { termsPort.inEffect(now()) }

    override suspend fun versions(kind: String): List<Terms> {
        val parsed =
            TermsKind.entries.firstOrNull { it.name == kind }
                ?: throw DomainException(ErrorCode.BAD_REQUEST, "unknown terms kind \"$kind\"")
        return txExecutor.readTx { termsPort.versions(parsed) }
    }

    override suspend fun signUpConsents(ids: List<String>): SignUpConsents {
        unique(ids)
        val current = inEffect()
        ids.firstOrNull { id -> current.none { it.id == id } }?.let { notInEffect(it) }
        if (current.any { it.required && it.id !in ids }) {
            throw DomainException(ErrorCode.BAD_REQUEST, "consent to every required terms in effect is needed")
        }
        return SignUpConsents(ids)
    }

    override suspend fun status(userId: String): Consents = txExecutor.readTx { statusOf(userId) }

    override suspend fun answer(
        userId: String,
        answers: List<Pair<String, Boolean>>,
    ) {
        unique(answers.map { it.first })
        try {
            txExecutor.tx {
                // The entry number is read first: an answer committed after it makes the append conflict.
                val lastSeq = termsPort.lastSeq(userId)
                val status = statusOf(userId)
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
                                id to ConsentAction.AGREED
                            }

                            else -> {
                                id to ConsentAction.WITHDRAWN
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
        page: Int,
        size: Int,
    ): ConsentPage {
        val pageSize = pageSize(page, size)
        return txExecutor.readTx {
            requireActive(userId)
            val (items, total) = termsPort.history(userId, page, pageSize)
            ConsentPage(items = items, page = page, size = pageSize, totalElements = total)
        }
    }

    /** Runs inside a transaction block. */
    private fun statusOf(userId: String): Consents {
        requireActive(userId)
        val current = termsPort.inEffect(now())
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
        const val MAX_PAGE_SIZE = 100
        const val MAX_PAGE = 1_000
        const val DEFAULT_PAGE_SIZE = 20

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

        private fun pageSize(
            page: Int,
            size: Int,
        ): Int {
            if (size !in 0..MAX_PAGE_SIZE) throw DomainException(ErrorCode.BAD_REQUEST, "size must be at most $MAX_PAGE_SIZE")
            if (page !in 0..MAX_PAGE) throw DomainException(ErrorCode.BAD_REQUEST, "page must be at most $MAX_PAGE")
            return if (size == 0) DEFAULT_PAGE_SIZE else size
        }
    }
}
