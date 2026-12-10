package com.matoo.user.adapter.`in`.ops

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.test.web.reactive.server.WebTestClient

class OpsControllerTest {
    private class Purge : WithdrawalUseCase {
        var calls = 0

        override suspend fun withdraw(userId: IdType) = Unit

        override suspend fun restore(userId: IdType) = false

        override suspend fun findRestorable(email: String): IdType? = null

        override suspend fun purgeWithdrawn(): Int = 3.also { calls++ }
    }

    private fun client(
        token: String,
        purge: Purge = Purge(),
    ) = WebTestClient
        .bindToController(OpsController(purge, token))
        .controllerAdvice(GlobalExceptionHandler())
        .build()

    private fun WebTestClient.purge(authorization: String?) =
        post()
            .uri("/internal/v1/users/purge-withdrawn")
            .apply { if (authorization != null) header(HttpHeaders.AUTHORIZATION, authorization) }
            .exchange()

    @Test
    fun `the purge needs the job token and answers the count`() {
        val purge = Purge()
        val client = client("s3cret", purge)
        client
            .purge("Bearer s3cret")
            .expectStatus()
            .isOk
            .expectBody()
            .json("""{"purged":3}""")
        client.purge("Bearer s3cre").expectStatus().isUnauthorized
        client.purge("s3cret").expectStatus().isUnauthorized
        client
            .purge(null)
            .expectStatus()
            .isUnauthorized
            .expectHeader()
            .contentType("application/problem+json")
        assert(purge.calls == 1)
    }

    @Test
    fun `without a job token the API is off`() {
        client("").purge("Bearer ").expectStatus().isNotFound
    }
}
