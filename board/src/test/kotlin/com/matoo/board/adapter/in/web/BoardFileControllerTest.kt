package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.model.FileInfo
import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.model.PresignResult
import com.matoo.board.application.port.`in`.FileUseCase
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.GlobalExceptionHandler
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Instant
import kotlin.test.Test

class BoardFileControllerTest {
    private val files =
        object : FileUseCase {
            override suspend fun delete(
                userId: String,
                fileId: String,
            ) = userId == "u-1" && fileId == "f-1"

            override suspend fun presign(
                userId: String,
                command: PresignCommand,
            ) = PresignResult(
                "f-1",
                "https://store/upload",
                "PUT",
                mapOf("Content-Type" to command.contentType),
                300,
                "https://cdn/f-1.png",
            )

            override suspend fun presignCallback(
                userId: String,
                fileId: String,
            ) = if (userId == "u-1" && fileId == "f-1") FileInfo("f-1", "a.png", "image/png", 4, "https://cdn/f-1.png") else null

            override suspend fun sweepStalePending(now: Instant) = 0
        }

    private val client =
        WebTestClient
            .bindToController(BoardFileController(files))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    @Test
    fun `presign answers 201 with how to upload`() {
        client
            .post()
            .uri("/api/v1/files/presign")
            .header(TraceConstants.HEADER_USER_ID, "u-1")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"fileName":"a.png","contentType":"image/png","size":4}""")
            .exchange()
            .expectStatus()
            .isCreated
            .expectBody()
            .jsonPath("$.fileId")
            .isEqualTo("f-1")
            .jsonPath("$.method")
            .isEqualTo("PUT")
            .jsonPath("$.headers['Content-Type']")
            .isEqualTo("image/png")
            .jsonPath("$.expiresIn")
            .isEqualTo(300)
    }

    @Test
    fun `callback answers the file, or 404`() {
        callback("u-1")
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.size")
            .isEqualTo(4)
            .jsonPath("$.url")
            .isEqualTo("https://cdn/f-1.png")
        callback("u-2").expectStatus().isNotFound
    }

    @Test
    fun `delete answers 204, or 404 for a missing or someone else's file`() {
        delete("u-1", "f-1").expectStatus().isNoContent
        delete("u-2", "f-1").expectStatus().isNotFound
        delete("u-1", "missing").expectStatus().isNotFound
    }

    private fun callback(userId: String) =
        client
            .post()
            .uri("/api/v1/files/presign/f-1/callback")
            .header(TraceConstants.HEADER_USER_ID, userId)
            .exchange()

    private fun delete(
        userId: String,
        fileId: String,
    ) = client
        .delete()
        .uri("/api/v1/files/$fileId")
        .header(TraceConstants.HEADER_USER_ID, userId)
        .exchange()
}
