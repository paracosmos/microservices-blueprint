package com.matoo.auth.adapter.`in`.web

import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.port.`in`.AuthUseCase
import com.matoo.auth.domain.model.IssuedToken
import com.matoo.auth.domain.model.SessionTokens
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.exception.TooManyRequestsException
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import kotlin.test.assertEquals

class AuthControllerTest {
    private class FakeAuth : AuthUseCase {
        var oauth: OAuthRequestModel? = null

        private val tokens = SessionTokens(IssuedToken("access", 900), IssuedToken("refresh", 1_209_600))

        override suspend fun signIn(
            email: String,
            password: String,
        ): SessionTokens =
            when (email) {
                "locked@example.com" -> throw TooManyRequestsException(42, "too many failed sign-ins")
                "kim@example.com" -> tokens
                else -> throw DomainException(ErrorCode.UNAUTHORIZED)
            }

        override suspend fun refresh(refreshToken: String): SessionTokens =
            if (refreshToken == "upstream") {
                throw WebClientResponseException.create(
                    401,
                    "Unauthorized",
                    HttpHeaders.EMPTY,
                    "{\"error\":\"secret detail\"}".toByteArray(),
                    null,
                )
            } else {
                tokens
            }

        override suspend fun signOut(refreshToken: String) {}

        override suspend fun oauth(model: OAuthRequestModel): SessionTokens = tokens.also { oauth = model }

        var changed: Triple<String, String, String>? = null

        override suspend fun changePassword(
            memberId: String,
            current: String,
            new: String,
        ) {
            if (current == "wrong") throw DomainException(ErrorCode.FORBIDDEN, "the current password is wrong")
            changed = Triple(memberId, current, new)
        }
    }

    private val auth = FakeAuth()
    private val client =
        WebTestClient
            .bindToController(AuthController(auth))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun post(
        path: String,
        body: String,
    ) = client
        .post()
        .uri(path)
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(body)
        .exchange()

    @Test
    fun `sign-in answers the shared token shape and is never cached`() {
        post("/api/v1/auth/signin", """{"email":"kim@example.com","password":"long-enough-passphrase"}""")
            .expectStatus()
            .isOk
            .expectHeader()
            .valueEquals("Cache-Control", "no-store")
            .expectHeader()
            .valueEquals("Pragma", "no-cache")
            .expectBody()
            .jsonPath("$.accessToken")
            .isEqualTo("access")
            .jsonPath("$.tokenType")
            .isEqualTo("Bearer")
            .jsonPath("$.expiresIn")
            .isEqualTo(900)
            .jsonPath("$.refreshToken")
            .isEqualTo("refresh")
            .jsonPath("$.refreshExpiresIn")
            .isEqualTo(1_209_600)
    }

    @Test
    fun `wrong credentials are 401, a locked email is 429 with Retry-After, a blank body is 400`() {
        post("/api/v1/auth/signin", """{"email":"x@example.com","password":"nope"}""").expectStatus().isUnauthorized
        post("/api/v1/auth/signin", """{"email":"locked@example.com","password":"nope"}""")
            .expectStatus()
            .isEqualTo(429)
            .expectHeader()
            .valueEquals("Retry-After", "42")
        post("/api/v1/auth/signin", """{"email":"","password":""}""").expectStatus().isBadRequest
    }

    @Test
    fun `refresh, sign-out and an upstream failure`() {
        post("/api/v1/auth/refresh", """{"refreshToken":"r"}""").expectStatus().isOk
        post("/api/v1/auth/signout", """{"refreshToken":"r"}""").expectStatus().isNoContent
        post("/api/v1/auth/refresh", """{"refreshToken":"upstream"}""")
            .expectStatus()
            .isEqualTo(502)
            .expectBody()
            .jsonPath("$.error")
            .doesNotExist()
    }

    @Test
    fun `oauth picks the provider from the path and 404s an unknown one`() {
        post("/api/v1/auth/oauth/google", """{"code":"c","codeVerifier":"v","name":"Kim"}""").expectStatus().isOk
        assertEquals("GOOGLE", auth.oauth?.provider?.name)
        assertEquals("Kim", auth.oauth?.name)
        post("/api/v1/auth/oauth/github", """{"code":"c","codeVerifier":"v"}""").expectStatus().isNotFound
        post("/api/v1/auth/oauth/apple", """{"code":"c","codeVerifier":"v","name":"${"x".repeat(51)}"}""").expectStatus().isBadRequest
    }

    @Test
    fun `password change needs the edge member header and checks the new length`() {
        fun change(body: String) =
            client
                .post()
                .uri("/api/v1/auth/password")
                .header("X-User-Id", "m-1")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
        change("""{"currentPassword":"old-passphrase","newPassword":"another-long-passphrase"}""").expectStatus().isNoContent
        assertEquals(Triple("m-1", "old-passphrase", "another-long-passphrase"), auth.changed)
        change("""{"currentPassword":"wrong","newPassword":"another-long-passphrase"}""").expectStatus().isForbidden
        change("""{"currentPassword":"old-passphrase","newPassword":"short"}""").expectStatus().isBadRequest
        post("/api/v1/auth/password", """{"currentPassword":"a","newPassword":"another-long-passphrase"}""").expectStatus().isUnauthorized
    }
}
