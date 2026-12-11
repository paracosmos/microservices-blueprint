package com.matoo.board.adapter.`in`.ops

import com.matoo.board.application.model.Page
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.core.support.exception.GlobalExceptionHandler
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.test.web.reactive.server.WebTestClient
import kotlin.test.assertEquals

class OpsControllerTest {
    private class Rebuild : PostSearchUseCase {
        var calls = 0

        override suspend fun search(
            text: String,
            page: Int,
            size: Int,
        ): Page<PostView> = error("unused")

        override suspend fun indexPost(postId: String) = Unit

        override suspend fun rebuild(): Long = 7L.also { calls++ }
    }

    private fun WebTestClient.reindex(authorization: String?) =
        post()
            .uri("/internal/v1/posts/reindex-search")
            .apply { if (authorization != null) header(HttpHeaders.AUTHORIZATION, authorization) }
            .exchange()

    private fun client(
        token: String,
        rebuild: Rebuild,
    ) = WebTestClient
        .bindToController(OpsController(rebuild, token))
        .controllerAdvice(GlobalExceptionHandler())
        .build()

    @Test
    fun `the rebuild needs the job token and answers the post count`() {
        val rebuild = Rebuild()
        val client = client("s3cret", rebuild)
        client
            .reindex("Bearer s3cret")
            .expectStatus()
            .isOk
            .expectBody()
            .json("""{"posts":7}""")
        client.reindex("Bearer s3cre").expectStatus().isUnauthorized
        client.reindex(null).expectStatus().isUnauthorized
        assertEquals(1, rebuild.calls)
    }

    @Test
    fun `without a job token the API is off`() {
        client("", Rebuild()).reindex("Bearer ").expectStatus().isNotFound
    }
}
