package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.model.AdminFile
import com.matoo.board.application.model.FileFilter
import com.matoo.board.application.model.FileSort
import com.matoo.board.application.model.FileState
import com.matoo.board.application.port.`in`.AdminFileUseCase
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import org.springframework.http.HttpMethod
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** The administrators' file API shape shared with the Rust service. */
class AdminFileControllerTest {
    private val at = Instant.ofEpochMilli(1_800_000_000_000)
    private val removed = mutableListOf<String>()
    private var filter: FileFilter? = null

    private val files =
        object : AdminFileUseCase {
            override suspend fun search(
                adminId: String,
                filter: FileFilter,
                page: PageQuery,
                sort: Sort<FileSort>,
            ): Page<AdminFile> {
                this@AdminFileControllerTest.filter = filter
                val file = AdminFile("f-1", "kim", "a.png", "image/png", 5, "secret-key", true, at, deletedAt = at)
                return Page(listOf(file), page, 1)
            }

            override suspend fun remove(
                adminId: String,
                fileId: String,
            ) {
                if (fileId != "f-1") throw DomainException(ErrorCode.NOT_FOUND)
                removed += "$adminId $fileId"
            }
        }

    private val client =
        WebTestClient
            .bindToController(AdminFileController(files))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun call(
        method: HttpMethod,
        path: String,
        userId: String? = "root",
        role: String? = "admin",
    ) = client
        .method(method)
        .uri("/api/v1/admin/files$path")
        .headers { headers ->
            userId?.let { headers.set("X-User-Id", it) }
            role?.let { headers.set("X-User-Role", it) }
        }.exchange()

    @Test
    fun `the list shows the state, not the storage key`() {
        call(HttpMethod.GET, "?status=deleted&ownerId=kim")
            .expectStatus()
            .isOk
            .expectBody()
            .json(
                """{"items":[{"id":"f-1","ownerId":"kim","fileName":"a.png","mimeType":"image/png","size":5,"status":"deleted",
                    "url":null,"createdAt":1800000000000,"deletedAt":1800000000000}],"page":0,"size":20,"totalElements":1}""",
            ).jsonPath("$.items[0].storageKey")
            .doesNotExist()
        assertEquals(FileState.DELETED to "kim", filter?.let { it.state to it.ownerId })
        call(HttpMethod.GET, "?status=ACTIVE")
            .expectStatus()
            .isBadRequest
            .expectBody()
            .jsonPath("$.detail")
            .isEqualTo("status must be one of: pending, active, deleted")
    }

    @Test
    fun `only an admin removes a file`() {
        for ((method, path) in listOf(HttpMethod.GET to "", HttpMethod.DELETE to "/f-1")) {
            call(method, path, userId = null).expectStatus().isUnauthorized
            call(method, path, role = null).expectStatus().isForbidden
        }
        assertEquals(emptyList(), removed)
        call(HttpMethod.DELETE, "/f-1").expectStatus().isNoContent
        call(HttpMethod.DELETE, "/none").expectStatus().isNotFound
        assertEquals(listOf("root f-1"), removed)
    }
}
