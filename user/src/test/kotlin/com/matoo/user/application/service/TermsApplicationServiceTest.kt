package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.PageQuery
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.model.TermsTranslation
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale.EN
import com.matoo.user.domain.model.SupportedLocale.KO
import com.matoo.user.domain.model.terms.ConsentAction
import com.matoo.user.domain.model.terms.Terms
import com.matoo.user.domain.model.terms.TermsKind
import com.matoo.user.domain.model.user.User
import com.matoo.user.support.NoopTxExecutor
import com.matoo.user.support.RecordingTermsPort
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Consent rules shared with the Rust service, against in-memory terms. */
class TermsApplicationServiceTest {
    private val now = Instant.parse("2026-12-10T12:00:00Z")

    private fun terms(
        id: String,
        kind: TermsKind,
        required: Boolean,
        effectiveAt: Instant,
    ) = Terms(id, kind, id, "Title $id", "Body", null, required, effectiveAt)

    private val tosOld = terms("tos-1", TermsKind.TOS, true, Instant.parse("2026-01-01T00:00:00Z"))
    private val tos = terms("tos-2", TermsKind.TOS, true, Instant.parse("2026-06-01T00:00:00Z"))
    private val tosNext = terms("tos-3", TermsKind.TOS, true, Instant.parse("2027-01-01T00:00:00Z"))
    private val marketing = terms("mkt-1", TermsKind.MARKETING, false, Instant.parse("2026-01-01T00:00:00Z"))

    private val english = TermsTranslation("tos-2", EN, "Terms", "Text", tos.effectiveAt)

    private val port = RecordingTermsPort(listOf(tosOld, tos, tosNext, marketing), listOf(english))
    private val users = Users()
    private val service = TermsApplicationService(port, users, NoopTxExecutor(), Clock.fixed(now, ZoneOffset.UTC))

    private class Users : UserQueryPort {
        override fun findById(id: String): User? = if (id == "u-1") User.create("u-1", "kim@example.com", null) else null

        override fun findByIdentity(
            provider: com.matoo.user.domain.model.provider.ProviderKey,
            providerUid: String,
        ): User? = null

        override fun findByEmail(email: String): User? = null

        override fun existsByEmail(email: String) = false

        override fun existsActiveAdmin() = false

        override fun hasAnyUser() = true

        override fun findRestorable(
            email: String,
            since: java.time.Instant,
        ): Restorable? = null
    }

    private fun code(block: suspend () -> Unit): ErrorCode = assertFailsWith<DomainException> { runBlocking { block() } }.errorCode

    @Test
    fun `only the newest version of each kind that has started is in effect`() =
        runBlocking {
            assertEquals(listOf("tos-2", "mkt-1"), service.inEffect(KO).map { it.id })
            assertEquals(listOf("tos-3", "tos-2", "tos-1"), service.versions("TOS", KO).map { it.id })
            assertEquals(ErrorCode.BAD_REQUEST, code { service.versions("tos", KO) })
        }

    @Test
    fun `sign-up needs every required version in effect and nothing else`() {
        runBlocking { assertEquals(listOf("tos-2"), service.signUpConsents(listOf("tos-2"), KO).entries.map { it.termsId }) }
        assertEquals(ErrorCode.BAD_REQUEST, code { service.signUpConsents(emptyList(), KO) })
        assertEquals(ErrorCode.BAD_REQUEST, code { service.signUpConsents(listOf("mkt-1"), KO) })
        assertEquals(ErrorCode.BAD_REQUEST, code { service.signUpConsents(listOf("tos-2", "tos-1"), KO) })
        assertEquals(ErrorCode.BAD_REQUEST, code { service.signUpConsents(listOf("tos-2", "tos-2"), KO) })
        assertEquals(ErrorCode.BAD_REQUEST, code { service.signUpConsents(List(17) { "x$it" }, KO) })
    }

    @Test
    fun `answers append history, skip unchanged ones and keep required consent`() =
        runBlocking {
            assertEquals(listOf("tos-2"), service.status("u-1", KO).pendingRequired)
            service.answer("u-1", listOf("tos-2" to true, "mkt-1" to true), KO)
            service.answer("u-1", listOf("tos-2" to true, "mkt-1" to false), KO)
            val status = service.status("u-1", KO)
            assertEquals(emptyList(), status.pendingRequired)
            assertEquals(listOf(true, false), status.items.map { it.agreed })
            assertEquals(ErrorCode.CONFLICT, code { service.answer("u-1", listOf("tos-2" to false), KO) })

            val history = service.history("u-1", PageQuery.of())
            assertEquals(3, history.totalElements)
            assertEquals(20, history.size)
            assertEquals(listOf(ConsentAction.WITHDRAWN, ConsentAction.AGREED, ConsentAction.AGREED), history.items.map { it.action })
            assertEquals(now, history.items.first().occurredAt)
        }

    @Test
    fun `an entry keeps the language of the text shown, the original where no translation exists`() =
        runBlocking {
            assertEquals(listOf(EN, KO), service.inEffect(EN).map { it.locale })
            assertEquals(listOf(EN), service.signUpConsents(listOf("tos-2"), EN).entries.map { it.locale })
            service.answer("u-1", listOf("tos-2" to true, "mkt-1" to true), EN)
            service.answer("u-1", listOf("mkt-1" to false), KO)
            assertEquals(listOf("tos-2" to EN, "mkt-1" to KO, "mkt-1" to KO), port.readIn)
        }

    @Test
    fun `unknown members and versions out of effect are refused`() {
        assertEquals(ErrorCode.NOT_FOUND, code { service.status("nobody", KO) })
        assertEquals(ErrorCode.BAD_REQUEST, code { service.answer("u-1", listOf("tos-1" to true), KO) })
    }
}
