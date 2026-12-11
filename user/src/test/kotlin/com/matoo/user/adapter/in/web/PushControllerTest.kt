package com.matoo.user.adapter.`in`.web

import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.`in`.PushUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import java.util.Collections
import kotlin.test.assertEquals

/** The push API shape shared with the Rust service. */
class PushControllerTest {
    private class Recording : PushUseCase {
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())

        override suspend fun subscribe(
            userId: String,
            command: PushSubscribeCommand,
        ) {
            calls.add("subscribe $userId ${command.endpoint}")
        }

        override suspend fun unsubscribe(
            userId: String,
            endpoint: String,
        ) {
            calls.add("unsubscribe $userId $endpoint")
        }

        override suspend fun sendToUser(
            userId: String,
            title: String,
            body: String,
            url: String?,
        ) {
            calls.add("send $userId $title")
        }
    }

    private val push = Recording()
    private val client =
        WebTestClient
            .bindToController(PushController(push, CoroutineScope(Dispatchers.Unconfined)))
            .controllerAdvice(GlobalExceptionHandler())
            .build()
    private val path = "/api/v1/users/me/push-subscriptions"
    private val body =
        """{"endpoint":"https://fcm.googleapis.com/fcm/send/abc","keys":{"p256dh":""" +
            """"BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4",""" +
            """"auth":"BTBZMqHH6r4Tts7J_aSIgg"}}"""

    private fun post(
        uri: String,
        json: String,
    ) = client
        .post()
        .uri(uri)
        .header("X-User-Id", "u1")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(json)
        .exchange()

    @Test
    fun `subscribe 201, foreign host 400, test 202, unsubscribe 204`() {
        post(path, body).expectStatus().isCreated
        post(path, body.replace("fcm.googleapis.com", "169.254.169.254")).expectStatus().isBadRequest
        post("$path/test", "").expectStatus().isAccepted
        client
            .delete()
            .uri { it.path(path).queryParam("endpoint", "https://fcm.googleapis.com/fcm/send/abc").build() }
            .header("X-User-Id", "u1")
            .exchange()
            .expectStatus()
            .isNoContent
        assertEquals(
            listOf(
                "subscribe u1 https://fcm.googleapis.com/fcm/send/abc",
                "send u1 테스트",
                "unsubscribe u1 https://fcm.googleapis.com/fcm/send/abc",
            ),
            push.calls,
        )
    }
}
