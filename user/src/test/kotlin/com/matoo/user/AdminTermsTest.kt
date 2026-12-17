package com.matoo.user

import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.PostgresTest
import com.matoo.user.adapter.`in`.web.AdminTermsController
import com.matoo.user.application.port.`in`.TermsUseCase
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Publishing terms through the controller, on the migrated PostgreSQL schema. */
@PostgresTest
class AdminTermsTest {
    @Autowired
    lateinit var controller: AdminTermsController

    @Autowired
    lateinit var terms: TermsUseCase

    @Autowired
    lateinit var audit: AuditPort

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var transactions: PlatformTransactionManager

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val client by lazy { WebTestClient.bindToController(controller).controllerAdvice(GlobalExceptionHandler()).build() }

    @BeforeEach
    fun admin() {
        jdbc.execute("truncate admin_audit_log")
        jdbc.execute("delete from terms")
        jdbc.execute("delete from users")
        jdbc.update("insert into users (id, email, nickname, role, created_at) values ('root', 'root@example.com', 'root', 'admin', now())")
    }

    private fun body(
        version: String,
        effectiveAt: String? = null,
        content: String = "text",
    ): String =
        jacksonObjectMapper().writeValueAsString(
            mapOf(
                "kind" to "TOS",
                "version" to version,
                "title" to "Terms",
                "content" to content,
                "required" to true,
                "effectiveAt" to effectiveAt,
            ),
        )

    private fun publish(
        body: String,
        role: String? = "admin",
    ) = client
        .post()
        .uri("/api/v1/admin/terms")
        .header("X-User-Id", "root")
        .headers { headers -> role?.let { headers.set("X-User-Role", it) } }
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(body)
        .exchange()

    private fun list(query: String) =
        client
            .get()
            .uri("/api/v1/admin/terms$query")
            .header("X-User-Id", "root")
            .header("X-User-Role", "admin")
            .exchange()

    private fun conflict(
        body: String,
        detail: String,
    ) = publish(body)
        .expectStatus()
        .isEqualTo(409)
        .expectBody()
        .jsonPath("$.detail")
        .isEqualTo(detail)

    @Test
    fun `a version is published once and recorded`() =
        runBlocking {
            publish(body("2", LATER))
                .expectStatus()
                .isCreated
                .expectBody()
                .jsonPath("$.effectiveAt")
                .isEqualTo("2037-01-01T00:00:00Z")
            assertTrue(terms.inEffect().isEmpty())
            publish(body("1", content = "가".repeat(50_000))).expectStatus().isCreated
            assertEquals(listOf("1"), terms.inEffect().map { it.version })

            conflict(body("2", "2037-02-01T00:00:00Z"), "this version already exists")
            conflict(body("3", LATER), "another version takes effect at that time")
            for (at in listOf(
                "2020-01-01T00:00:00Z",
                "2037-01-01T00:00:00",
                "2037-01-01T00:00Z",
                "tomorrow",
                "2037-01-01T00:00:00+09:00:00",
            )) {
                publish(body("4", at))
                    .expectStatus()
                    .isBadRequest
                    .expectBody()
                    .jsonPath("$.detail")
                    .isEqualTo(
                        if (at.startsWith(
                                "2020",
                            )
                        ) {
                            "effectiveAt must not be in the past"
                        } else {
                            "effectiveAt must be an RFC 3339 time with an offset"
                        },
                    )
            }
            for (at in listOf("2038-01-01T00:00:00Z", "9999-12-31T23:59:59-01:00")) {
                publish(body("4", at)).expectStatus().isBadRequest
            }

            list("?kind=TOS&size=1")
                .expectStatus()
                .isOk
                .expectBody()
                .jsonPath("$.totalElements")
                .isEqualTo(2)
                .jsonPath("$.items[0].version")
                .isEqualTo("2")
            list("?kind=PRIVACY").expectBody().jsonPath("$.totalElements").isEqualTo(0)
            list("?kind=tos")
                .expectStatus()
                .isBadRequest
                .expectBody()
                .jsonPath("$.detail")
                .isEqualTo("kind must be one of: TOS, PRIVACY, MARKETING")

            val log = tx.readTx { audit.find(AuditFilter(action = "terms.publish"), PageQuery.of()) }.items
            assertEquals(setOf("1", "2"), log.map { it.detail["version"] }.toSet())
            assertEquals(setOf("terms" to "TOS"), log.map { it.targetType to it.detail["kind"] }.toSet())
        }

    @Test
    fun `only a current admin publishes`() {
        publish(body("1"), role = null).expectStatus().isForbidden
        jdbc.update("update users set role = null")
        publish(body("1")).expectStatus().isForbidden
        list("").expectStatus().isForbidden
        assertEquals(0, jdbc.queryForObject("select count(*) from terms", Int::class.java))
    }

    @Test
    fun `of two admins publishing the same version one gets 409`() {
        val second =
            TransactionTemplate(transactions).execute {
                jdbc.update(
                    "insert into terms (id, kind, version, title, content, required, effective_at, created_at) " +
                        "values ('t1', 'TOS', '2', 't', 'c', true, '2036-01-01T00:00:00Z', now())",
                )
                val waiting = CompletableFuture.runAsync { conflict(body("2", LATER), "this version already exists") }
                TimeUnit.MILLISECONDS.sleep(300)
                assertFalse(waiting.isDone, "waits for the first")
                waiting
            }
        second.get(10, TimeUnit.SECONDS)
    }

    private companion object {
        const val LATER = "2037-01-01T09:00:00.5+09:00"
    }
}
