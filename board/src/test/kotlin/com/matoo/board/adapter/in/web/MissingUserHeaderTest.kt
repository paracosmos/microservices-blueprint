package com.matoo.board.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.GlobalExceptionHandler
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import kotlin.test.Test

/** A required x-user-id that is absent means the caller is not signed in: 401; other missing values stay 400. */
class MissingUserHeaderTest {
    @RestController
    class Probe {
        @GetMapping("/me")
        fun me(
            @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        ) = userId

        @GetMapping("/other")
        fun other(
            @RequestHeader("x-other") other: String,
        ) = other
    }

    private val client = WebTestClient.bindToController(Probe()).controllerAdvice(GlobalExceptionHandler()).build()

    @Test
    fun `missing user header is 401`() {
        client
            .get()
            .uri("/me")
            .exchange()
            .expectStatus()
            .isUnauthorized
        client
            .get()
            .uri("/me")
            .header(TraceConstants.HEADER_USER_ID, "u-1")
            .exchange()
            .expectStatus()
            .isOk
    }

    @Test
    fun `another missing header is 400`() {
        client
            .get()
            .uri("/other")
            .exchange()
            .expectStatus()
            .isBadRequest
    }
}
