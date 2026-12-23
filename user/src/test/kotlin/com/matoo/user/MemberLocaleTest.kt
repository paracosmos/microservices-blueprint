package com.matoo.user

import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.testsupport.PostgresTest
import com.matoo.user.adapter.`in`.web.UserController
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.provider.ProviderKey
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.reactive.server.WebTestClient
import kotlin.test.assertEquals

/** The language of a member through the controller, on the migrated PostgreSQL schema. */
@PostgresTest
class MemberLocaleTest {
    @Autowired
    lateinit var controller: UserController

    @Autowired
    lateinit var users: UserUseCase

    @Autowired
    lateinit var withdrawals: WithdrawalUseCase

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val client by lazy { WebTestClient.bindToController(controller).controllerAdvice(GlobalExceptionHandler()).build() }

    // Other test classes share the schema and delete the members.
    @AfterEach
    fun unlink() {
        jdbc.execute("delete from user_identities")
        jdbc.execute("delete from terms_consents")
        jdbc.execute("delete from terms_translations")
    }

    @BeforeEach
    fun clean() {
        jdbc.execute("delete from outbox_events")
        jdbc.execute("delete from terms_consents")
        jdbc.execute("delete from terms_translations")
        jdbc.execute("delete from terms")
        jdbc.execute("delete from users")
        jdbc.update("insert into users (id, email, nickname, created_at) values ('kim', 'kim@example.com', 'kim', now())")
    }

    private fun signUp(
        email: String,
        extra: String = "",
    ) = client
        .post()
        .uri("/api/v1/users")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("""{"email":"$email","password":"long-enough-passphrase","nickname":"lee"$extra}""")
        .exchange()

    private fun patch(
        body: String,
        member: String = "kim",
    ) = client
        .patch()
        .uri("/api/v1/users/me")
        .header("X-User-Id", member)
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(body)
        .exchange()

    private fun events() = jdbc.queryForObject("select count(*) from outbox_events", Int::class.java)

    @Test
    fun `sign-up stores a known language and defaults to ko`() {
        signUp("a@example.com")
            .expectStatus()
            .isCreated
            .expectBody()
            .jsonPath("$.locale")
            .isEqualTo("ko")
        signUp("b@example.com", ""","locale":"en"""")
            .expectStatus()
            .isCreated
            .expectBody()
            .jsonPath("$.locale")
            .isEqualTo("en")
        signUp("c@example.com", ""","locale":"fr"""").expectStatus().isBadRequest
        assertEquals("en", jdbc.queryForObject("select locale from users where email = 'b@example.com'", String::class.java))
    }

    @Test
    fun `an agreement at sign-up keeps the language of the text`() {
        jdbc.update(
            "insert into terms (id, kind, version, title, content, required, effective_at, created_at) values " +
                "('tos', 'TOS', '1', 't', 'c', true, '2026-01-01T00:00:00Z', now()), " +
                "('prv', 'PRIVACY', '1', 't', 'c', true, '2026-01-01T00:00:00Z', now())",
        )
        jdbc.update("insert into terms_translations (terms_id, locale, title, content, created_at) values ('tos', 'en', 't', 'c', now())")
        signUp("a@example.com", ""","locale":"en","agreedTermsIds":["tos","prv"]""").expectStatus().isCreated
        val languages = jdbc.queryForList("select terms_id, locale from terms_consents").associate { it["terms_id"] to it["locale"] }
        assertEquals(mapOf<Any?, Any?>("tos" to "en", "prv" to "ko"), languages)
    }

    @Test
    fun `a profile change keeps what is not given and only a nickname is published`() {
        patch("""{"locale":"en"}""")
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.locale")
            .isEqualTo("en")
            .jsonPath("$.nickname")
            .isEqualTo("kim")
        assertEquals(0, events())
        patch("""{"nickname":"lee"}""").expectBody().jsonPath("$.locale").isEqualTo("en")
        assertEquals(1, events())
        patch("""{"nickname":"park","locale":"ko"}""")
            .expectBody()
            .jsonPath("$.nickname")
            .isEqualTo("park")
            .jsonPath("$.locale")
            .isEqualTo("ko")

        for (body in listOf("{}", """{"locale":"fr"}""", """{"nickname":" "}""", """{"nickname":"choi","locale":"fr"}""")) {
            patch(body).expectStatus().isBadRequest
        }
        patch("""{"locale":"en"}""", member = "none").expectStatus().isNotFound
        assertEquals("park", jdbc.queryForObject("select nickname from users where id = 'kim'", String::class.java))
    }

    @Test
    fun `a stored language this release does not know reads as ko`() =
        runBlocking {
            jdbc.update("update users set locale = 'fr'")
            assertEquals("ko", users.me("kim").locale)
        }

    @Test
    fun `an oauth sign-in sets the language only of a new member`() =
        runBlocking {
            for (locale in listOf(SupportedLocale.EN, SupportedLocale.KO)) {
                users.signinOAuth(OAuthSigninCommand("new@example.com", ProviderKey.GOOGLE, "g-1", "New", locale = locale))
                assertEquals("en", jdbc.queryForObject("select locale from users where email = 'new@example.com'", String::class.java))
            }
        }

    @Test
    fun `a withdrawn member keeps the language for the recovery mail`() =
        runBlocking {
            jdbc.update("update users set locale = 'en', deleted_at = now()")
            assertEquals(SupportedLocale.EN, withdrawals.findRestorable("kim@example.com")?.locale)
        }
}
