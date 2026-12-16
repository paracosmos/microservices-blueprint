package com.matoo.user.adapter.`in`.web

import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.user.application.port.`in`.AccountRecoveryUseCase
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import kotlin.test.assertEquals

/** The recovery API shape shared with the Rust service. */
class AccountRecoveryControllerTest {
    private class Recording : AccountRecoveryUseCase {
        val calls = mutableListOf<String>()

        override suspend fun requestRecovery(email: String) {
            calls.add("request $email")
        }

        override suspend fun confirmRecovery(
            email: String,
            code: String,
        ) {
            calls.add("confirm $email $code")
        }
    }

    private val recovery = Recording()
    private val client =
        WebTestClient
            .bindToController(AccountRecoveryController(recovery))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun post(
        path: String,
        body: String,
    ) = client
        .post()
        .uri("/api/v1/users/recovery/$path")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(body)
        .exchange()

    @Test
    fun `request answers 202 and confirm 204`() {
        post("request", """{"email":"gone@example.com"}""").expectStatus().isAccepted
        post("confirm", """{"email":"gone@example.com","code":"ABCD1234"}""").expectStatus().isNoContent
        assertEquals(listOf("request gone@example.com", "confirm gone@example.com ABCD1234"), recovery.calls)
    }
}
