package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.model.TermsTranslation
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.application.service.TermsApplicationService
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.terms.Terms
import com.matoo.user.domain.model.terms.TermsKind
import com.matoo.user.domain.model.user.User
import com.matoo.user.support.NoopTxExecutor
import com.matoo.user.support.RecordingTermsPort
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals

/** The consent API shape shared with the Rust service. */
class TermsControllerTest {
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

    private val now = Instant.parse("2026-12-10T12:00:00Z")
    private val tos = Terms("tos-1", TermsKind.TOS, "2026-12", "Terms", "Body", null, true, Instant.parse("2026-01-01T00:00:00Z"))
    private val mkt = Terms("mkt-1", TermsKind.MARKETING, "2026-12", "Mail", "Body", null, false, Instant.parse("2026-01-01T00:00:00Z"))
    private val english = TermsTranslation("tos-1", SupportedLocale.EN, "Terms of Service", "English", tos.effectiveAt)
    private val port = RecordingTermsPort(listOf(tos, mkt), listOf(english))
    private val service =
        TermsApplicationService(port, Users(), NoopTxExecutor(), Clock.fixed(now, ZoneOffset.UTC))
    private val client =
        WebTestClient
            .bindToController(TermsController(service))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun answer(body: String) =
        client
            .post()
            .uri("/api/v1/users/me/consents")
            .header("X-User-Id", "u-1")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(body)
            .exchange()

    @Test
    fun `public terms list and versions by kind`() {
        client
            .get()
            .uri("/api/v1/terms")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$[0].id")
            .isEqualTo("tos-1")
            .jsonPath("$[0].effectiveAt")
            .isEqualTo("2026-01-01T00:00:00Z")
            .jsonPath("$[0].contentUrl")
            .doesNotExist()
        client
            .get()
            .uri("/api/v1/terms/TOS/versions")
            .exchange()
            .expectStatus()
            .isOk
        client
            .get()
            .uri("/api/v1/terms/nope/versions")
            .exchange()
            .expectStatus()
            .isBadRequest
    }

    private fun get(uri: String) =
        client
            .get()
            .uri(uri)
            .header("X-User-Id", "u-1")
            .exchange()

    @Test
    fun `terms come in the asked language, else in the original`() {
        for ((uri, path) in listOf(
            "/api/v1/terms" to "$[0]",
            "/api/v1/terms/TOS/versions" to "$[0]",
            "/api/v1/users/me/consents" to "$.items[0].terms",
        )) {
            for ((query, locale, title) in listOf(
                Triple("", "ko", "Terms"),
                Triple("?locale=ko", "ko", "Terms"),
                Triple("?locale=en", "en", "Terms of Service"),
            )) {
                get(uri + query)
                    .expectStatus()
                    .isOk
                    .expectBody()
                    .jsonPath("$path.locale")
                    .isEqualTo(locale)
                    .jsonPath("$path.title")
                    .isEqualTo(title)
            }
            get("$uri?locale=fr").expectStatus().isBadRequest
        }
        get("/api/v1/terms?locale=en").expectBody().jsonPath("$[1].locale").isEqualTo("ko")

        answer("""{"answers":[{"termsId":"tos-1","agreed":true}],"locale":"fr"}""").expectStatus().isBadRequest
        answer("""{"answers":[{"termsId":"tos-1","agreed":true}],"locale":"en"}""").expectStatus().isNoContent
        assertEquals(listOf("tos-1" to SupportedLocale.EN), port.readIn)
    }

    @Test
    fun `consents answer, state and history`() {
        client
            .get()
            .uri("/api/v1/users/me/consents")
            .header("X-User-Id", "u-1")
            .exchange()
            .expectBody()
            .jsonPath("$.pendingRequired[0]")
            .isEqualTo("tos-1")
            .jsonPath("$.items[0].agreed")
            .isEqualTo(false)

        answer("""{"answers":[{"termsId":"tos-1","agreed":true},{"termsId":"mkt-1","agreed":true}]}""").expectStatus().isNoContent
        answer("""{"answers":[{"termsId":"tos-1","agreed":false}]}""").expectStatus().isEqualTo(409)
        answer("""{"answers":[{"termsId":"old","agreed":true}]}""").expectStatus().isBadRequest
        val tooMany = (1..17).joinToString(",") { """{"termsId":"t$it","agreed":true}""" }
        answer("""{"answers":[$tooMany]}""").expectStatus().isBadRequest

        client
            .get()
            .uri("/api/v1/users/me/consents")
            .header("X-User-Id", "u-1")
            .exchange()
            .expectBody()
            .jsonPath("$.pendingRequired.length()")
            .isEqualTo(0)
            .jsonPath("$.items[0].answeredAt")
            .isEqualTo("2026-12-10T12:00:00Z")
        client
            .get()
            .uri("/api/v1/users/me/consents/history")
            .header("X-User-Id", "u-1")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.totalElements")
            .isEqualTo(2)
            .jsonPath("$.size")
            .isEqualTo(20)
            .jsonPath("$.page")
            .isEqualTo(0)
            .jsonPath("$.items[0].action")
            .isEqualTo("agreed")
            .jsonPath("$.items[0].occurredAt")
            .isEqualTo("2026-12-10T12:00:00Z")
        client
            .get()
            .uri("/api/v1/users/me/consents/history?size=101")
            .header("X-User-Id", "u-1")
            .exchange()
            .expectStatus()
            .isBadRequest
            .expectBody()
            .jsonPath("$.detail")
            .isEqualTo("size must be between 0 and 100")
    }

    @Test
    fun `member paths need the edge header`() {
        client
            .get()
            .uri("/api/v1/users/me/consents")
            .exchange()
            .expectStatus()
            .isUnauthorized
        client
            .get()
            .uri("/api/v1/users/me/consents/history?size=101")
            .header("X-User-Id", "u-1")
            .exchange()
            .expectStatus()
            .isBadRequest
    }
}
