package com.matoo.user

import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.PostgresTest
import com.matoo.user.adapter.`in`.web.NotificationController
import com.matoo.user.application.port.out.NotificationPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.domain.model.notification.Notification
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** The notifications of a member through the controller, on the migrated PostgreSQL schema. */
@PostgresTest
class NotificationInboxTest {
    @Autowired
    lateinit var controller: NotificationController

    @Autowired
    lateinit var notifications: NotificationPort

    @Autowired
    lateinit var members: UserCommandPort

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val client by lazy { WebTestClient.bindToController(controller).controllerAdvice(GlobalExceptionHandler()).build() }
    private val path = "/api/v1/users/me/notifications"

    @BeforeEach
    fun clean() {
        jdbc.execute("delete from notifications")
    }

    private fun keep(
        id: String,
        userId: String,
        at: Instant,
    ) = runBlocking {
        tx.tx { notifications.insertIfAbsent(Notification(id, userId, Notification.COMMENT_ON_POST, mapOf("postId" to "p1"), at)) }
    }

    private fun row(id: String) = jdbc.queryForMap("select * from notifications where id = ?", id)

    @Test
    fun `a notification is kept once, read once and listed newest first`() {
        val at = Instant.parse("2026-12-24T03:00:00.123456Z")
        keep("n1", "inbox-kim", at)
        keep("n2", "inbox-kim", at.plusSeconds(1))
        keep("n3", "inbox-lee", at)
        client
            .post()
            .uri("$path/read")
            .header("X-User-Id", "inbox-kim")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"ids":["n1","n3"]}""")
            .exchange()
            .expectStatus()
            .isNoContent
        val read = row("n1")
        assertNotNull(read["read_at"])
        assertEquals(null, row("n3")["read_at"])

        keep("n1", "inbox-kim", at.plusSeconds(60))
        assertEquals(read, row("n1"), "a later delivery changes nothing")
        client
            .get()
            .uri(path)
            .header("X-User-Id", "inbox-kim")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$[*].id")
            .isEqualTo(listOf("n2", "n1"))
            .jsonPath("$[0].readAt")
            .isEmpty
            .jsonPath("$[1].createdAt")
            .isEqualTo("2026-12-24T03:00:00.123456Z")
            .jsonPath("$[1].payload.postId")
            .isEqualTo("p1")
    }

    @Test
    fun `the purge deletes the notifications of the members it deletes`() {
        val now = Instant.now()
        jdbc.update(
            "insert into users (id, email, nickname, created_at, deleted_at) values " +
                "('inbox-gone', 'inbox-gone@example.com', 'gone', now(), now() - interval '40 days')",
        )
        keep("n1", "inbox-gone", now)
        keep("n2", "inbox-kim", now)
        runBlocking { tx.tx { members.purgeWithdrawnBefore(now.minus(Duration.ofDays(30)), 500) } }
        assertEquals(listOf("n2"), jdbc.queryForList("select id from notifications", String::class.java))
    }

    @Test
    fun `a request without a member is a 401`() {
        client
            .get()
            .uri(path)
            .exchange()
            .expectStatus()
            .isUnauthorized
        client
            .post()
            .uri("$path/read")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"ids":["n1"]}""")
            .exchange()
            .expectStatus()
            .isUnauthorized
    }
}
