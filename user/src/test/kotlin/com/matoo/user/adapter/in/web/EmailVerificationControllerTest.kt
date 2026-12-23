package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.exception.TooManyRequestsException
import com.matoo.user.adapter.`in`.web.dto.EmailVerificationConfirmRequest
import com.matoo.user.application.model.MemberView
import com.matoo.user.application.model.SignUpConsents
import com.matoo.user.application.port.`in`.EmailVerificationUseCase
import com.matoo.user.application.port.`in`.TermsUseCase
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import java.lang.reflect.Proxy
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The email verification API shape shared with the Rust service. */
class EmailVerificationControllerTest {
    private class Recording : EmailVerificationUseCase {
        val calls = mutableListOf<String>()

        override fun signedUp(userId: IdType) {
            calls.add("signed up $userId")
        }

        override suspend fun resend(userId: IdType) {
            if (userId == "early") throw TooManyRequestsException(42, "no verification mail can be sent for now")
            calls.add("resend $userId")
        }

        override suspend fun confirm(
            userId: IdType,
            token: String,
        ) {
            calls.add("confirm $userId $token")
        }
    }

    /** A port that answers only the calls in [answers]. */
    private inline fun <reified T> only(vararg answers: Pair<String, Any>): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            answers.toMap()[method.name] ?: error("unexpected call: ${method.name}")
        } as T

    private val verification = Recording()
    private val client =
        WebTestClient
            .bindToController(
                EmailVerificationController(verification),
                UserController(
                    only<UserUseCase>("signupLocal" to MemberView("m-1", "kim@example.com", "kim", "ko")),
                    only<TermsUseCase>("signUpConsents" to SignUpConsents.NONE),
                    only<WithdrawalUseCase>(),
                    verification,
                ),
            ).controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun post(
        path: String,
        member: String?,
        body: String? = null,
    ): WebTestClient.ResponseSpec {
        val request = client.post().uri("/api/v1/users$path")
        member?.let { request.header("X-User-Id", it) }
        body?.let { request.contentType(MediaType.APPLICATION_JSON).bodyValue(it) }
        return request.exchange()
    }

    @Test
    fun `resend answers 202 and confirm 204`() {
        post("/me/email-verification", "m-1").expectStatus().isAccepted
        post("/me/email-verification/confirm", "m-1", """{"token":"t1"}""").expectStatus().isNoContent
        assertEquals(listOf("resend m-1", "confirm m-1 t1"), verification.calls)
    }

    @Test
    fun `a resend over the limit is 429 with Retry-After`() {
        post("/me/email-verification", "early")
            .expectStatus()
            .isEqualTo(429)
            .expectHeader()
            .valueEquals("Retry-After", "42")
    }

    @Test
    fun `a signed-out caller gets 401 and a body without a token 400`() {
        post("/me/email-verification", null).expectStatus().isUnauthorized
        post("/me/email-verification/confirm", null, """{"token":"t1"}""").expectStatus().isUnauthorized
        post("/me/email-verification/confirm", "m-1", "{}").expectStatus().isBadRequest
        assertEquals(emptyList(), verification.calls)
        assertFalse("t1" in EmailVerificationConfirmRequest("t1").toString())
    }

    @Test
    fun `a sign-up starts the verification mail`() {
        val body = """{"email":"kim@example.com","password":"${UUID.randomUUID()}","nickname":"kim"}"""
        post("", null, body).expectStatus().isCreated
        assertEquals(listOf("signed up m-1"), verification.calls)
    }
}
