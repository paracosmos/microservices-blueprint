package com.matoo.user.adapter.`in`.web

import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.user.application.port.`in`.PasswordResetUseCase
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import java.util.UUID
import kotlin.test.assertEquals

/** The password reset API shape shared with the Rust service. */
class PasswordResetControllerTest {
    private class Recording : PasswordResetUseCase {
        val calls = mutableListOf<String>()

        override suspend fun requestReset(email: String) {
            calls.add("request $email")
        }

        override suspend fun confirmReset(
            email: String,
            code: String,
            newPassword: String,
        ) {
            calls.add("confirm $email $code $newPassword")
        }
    }

    private val reset = Recording()
    private val client =
        WebTestClient
            .bindToController(PasswordResetController(reset))
            .controllerAdvice(GlobalExceptionHandler())
            .build()
    private val password = UUID.randomUUID().toString()

    private fun post(
        path: String,
        body: String,
    ) = client
        .post()
        .uri("/api/v1/users/password-reset/$path")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(body)
        .exchange()

    @Test
    fun `request answers 202 and confirm 204`() {
        post("request", """{"email":"kim@example.com"}""").expectStatus().isAccepted
        post("confirm", """{"email":"kim@example.com","code":"ABCD1234","newPassword":"$password"}""").expectStatus().isNoContent
        assertEquals(listOf("request kim@example.com", "confirm kim@example.com ABCD1234 $password"), reset.calls)
    }

    @Test
    fun `a malformed email or a password outside the policy is 400 before the code is checked`() {
        post("request", """{"email":"kim"}""").expectStatus().isBadRequest
        post("confirm", """{"email":"kim","code":"ABCD1234","newPassword":"$password"}""").expectStatus().isBadRequest
        for (refused in listOf("a".repeat(14), "a".repeat(129))) {
            post("confirm", """{"email":"kim@example.com","code":"ABCD1234","newPassword":"$refused"}""").expectStatus().isBadRequest
        }
        assertEquals(emptyList(), reset.calls)
    }
}
