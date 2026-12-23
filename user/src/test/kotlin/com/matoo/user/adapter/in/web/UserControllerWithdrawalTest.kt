package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.port.`in`.EmailVerificationUseCase
import com.matoo.user.application.port.`in`.TermsUseCase
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import org.junit.jupiter.api.Test
import org.springframework.test.web.reactive.server.WebTestClient
import java.lang.reflect.Proxy

/** The withdrawal API shape shared with the Rust service. */
class UserControllerWithdrawalTest {
    private class Withdrawals : WithdrawalUseCase {
        val withdrawn = mutableSetOf<IdType>()
        var storeDown = false

        override suspend fun withdraw(userId: IdType) {
            withdrawn += userId
        }

        override suspend fun restore(userId: IdType): Boolean {
            if (storeDown) throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "sessions could not be ended, try again")
            return withdrawn.remove(userId)
        }

        override suspend fun findRestorable(email: String): Restorable? = null

        override suspend fun purgeWithdrawn(): Int = 0
    }

    // The endpoints under test never reach these use cases.
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("unexpected call: ${method.name}")
        } as T

    private val withdrawals = Withdrawals()
    private val client =
        WebTestClient
            .bindToController(
                UserController(unused<UserUseCase>(), unused<TermsUseCase>(), withdrawals, unused<EmailVerificationUseCase>()),
            ).controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun call(
        method: String,
        uri: String,
    ) = client
        .method(
            org.springframework.http.HttpMethod
                .valueOf(method),
        ).uri(uri)
        .header("X-User-Id", "u-1")
        .exchange()

    @Test
    fun `withdraw answers 204 and restore answers 204 once, then 404`() {
        call("DELETE", "/api/v1/users/me").expectStatus().isNoContent
        call("POST", "/api/v1/users/me/restore").expectStatus().isNoContent
        call("POST", "/api/v1/users/me/restore")
            .expectStatus()
            .isNotFound
            .expectHeader()
            .contentType("application/problem+json")
        call("PATCH", "/api/v1/users/me/restore").expectStatus().is4xxClientError
    }

    @Test
    fun `restore answers 503 when sessions cannot be ended`() {
        withdrawals.withdrawn += "u-1"
        withdrawals.storeDown = true
        call("POST", "/api/v1/users/me/restore").expectStatus().isEqualTo(503)
    }
}
