package com.matoo.user.adapter.`in`.web

import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.user.application.service.NotificationInboxApplicationService
import com.matoo.user.domain.model.notification.Notification
import com.matoo.user.support.InMemoryNotifications
import com.matoo.user.support.NoopTxExecutor
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The notification API shape shared with the Rust service. */
class NotificationControllerTest {
    private val rows = InMemoryNotifications()
    private val client =
        WebTestClient
            .bindToController(NotificationController(NotificationInboxApplicationService(rows, NoopTxExecutor())))
            .controllerAdvice(GlobalExceptionHandler())
            .build()
    private val path = "/api/v1/users/me/notifications"

    private fun read(
        userId: String,
        count: Int,
    ) = client
        .post()
        .uri("$path/read")
        .header("X-User-Id", userId)
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(mapOf("ids" to List(count) { "n1" }))
        .exchange()
        .expectStatus()

    @Test
    fun `a member lists and reads only their own`() {
        rows.insertIfAbsent(
            Notification("n1", "u1", Notification.COMMENT_ON_POST, mapOf("postId" to "p1", "commentId" to "n1"), Instant.EPOCH),
        )

        read("u1", 0).isBadRequest
        read("u1", 51).isBadRequest
        read("u2", 1).isNoContent
        assertNull(rows.latest("u1", 1).single().readAt)

        client
            .get()
            .uri(path)
            .header("X-User-Id", "u1")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .json(
                """[{"id":"n1","kind":"COMMENT_ON_POST","payload":{"postId":"p1","commentId":"n1"},""" +
                    """"createdAt":"1970-01-01T00:00:00Z","readAt":null}]""",
            )

        read("u1", 50).isNoContent
        val first = assertNotNull(rows.latest("u1", 1).single().readAt)
        read("u1", 1).isNoContent
        assertEquals(first, rows.latest("u1", 1).single().readAt)
    }
}
