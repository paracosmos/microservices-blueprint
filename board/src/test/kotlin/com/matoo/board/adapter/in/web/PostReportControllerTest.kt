package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.port.`in`.PostReportUseCase
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.exception.ServiceUnavailableException
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import kotlin.test.Test
import kotlin.test.assertEquals

/** HTTP shape of a report, shared with the Rust service. */
class PostReportControllerTest {
    private val calls = mutableListOf<String>()

    private val reports =
        PostReportUseCase { postId, userId, reason ->
            if (postId == "busy") throw ServiceUnavailableException(1, "busy", null)
            calls += "$postId $userId $reason"
        }

    private val client =
        WebTestClient
            .bindToController(PostReportController(reports))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun report(
        postId: String,
        member: String?,
        body: String = """{"reason":"spam"}""",
    ) = client
        .post()
        .uri("/api/v1/posts/$postId/reports")
        .headers { headers -> member?.let { headers.set(TraceConstants.HEADER_USER_ID, it) } }
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(body)
        .exchange()

    @Test
    fun `a report needs a member and a reason, and a busy post says when to retry`() {
        report("p-1", "u-1").expectStatus().isNoContent
        for (member in listOf(null, "")) report("p-1", member).expectStatus().isUnauthorized
        report("p-1", "u-1", "{}").expectStatus().isBadRequest
        report("busy", "u-1")
            .expectStatus()
            .isEqualTo(503)
            .expectHeader()
            .valueEquals(HttpHeaders.RETRY_AFTER, "1")
        assertEquals(listOf("p-1 u-1 spam"), calls)
    }
}
