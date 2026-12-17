package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.model.AdminComment
import com.matoo.board.application.model.CommentFilter
import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentStatus
import com.matoo.board.application.port.`in`.AdminCommentUseCase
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

/** The administrators' comment API shape shared with the Rust service. */
class AdminCommentControllerTest {
    private val at = Instant.ofEpochMilli(1_800_000_000_000)
    private val removed = mutableListOf<String>()
    private var filter: CommentFilter? = null

    private val comments =
        object : AdminCommentUseCase {
            override suspend fun search(
                adminId: String,
                filter: CommentFilter,
                page: PageQuery,
                sort: Sort<CommentSort>,
            ): Page<AdminComment> {
                this@AdminCommentControllerTest.filter = filter
                return Page(listOf(AdminComment("c-1", "p-1", "kim", "Kim", "hi", at)), page, 1)
            }

            override suspend fun remove(
                adminId: String,
                commentId: String,
            ) {
                if (commentId != "c-1") throw DomainException(ErrorCode.NOT_FOUND)
                removed += "$adminId $commentId"
            }
        }

    private val client =
        WebTestClient
            .bindToController(AdminCommentController(comments))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun call(
        method: HttpMethod,
        path: String,
        userId: String? = "root",
        role: String? = "admin",
    ) = client
        .method(method)
        .uri("/api/v1/admin/comments$path")
        .headers { headers ->
            userId?.let { headers.set("X-User-Id", it) }
            role?.let { headers.set("X-User-Role", it) }
        }.exchange()

    @Test
    fun `the list names each comment's post and author`() {
        call(HttpMethod.GET, "?status=visible&postId=p-1&authorId=kim&q=hi")
            .expectStatus()
            .isOk
            .expectBody()
            .json(
                """{"items":[{"id":"c-1","postId":"p-1","authorId":"kim","authorNickname":"Kim","body":"hi",
                    "createdAt":1800000000000,"deletedAt":null}],"page":0,"size":20,"totalElements":1}""",
            )
        assertEquals(
            listOf(CommentStatus.VISIBLE, "p-1", "kim", "hi"),
            filter?.let { listOf(it.status, it.postId, it.authorId, it.body?.value) },
        )
        call(HttpMethod.GET, "?status=hidden")
            .expectStatus()
            .isBadRequest
            .expectBody()
            .jsonPath("$.detail")
            .isEqualTo("status must be one of: visible, deleted")
    }

    @Test
    fun `only an admin removes a comment`() {
        for ((method, path) in listOf(HttpMethod.GET to "", HttpMethod.DELETE to "/c-1")) {
            call(method, path, userId = null).expectStatus().isUnauthorized
            call(method, path, role = null).expectStatus().isForbidden
        }
        assertEquals(emptyList(), removed)
        call(HttpMethod.DELETE, "/c-1").expectStatus().isNoContent
        call(HttpMethod.DELETE, "/none").expectStatus().isNotFound
        assertEquals(listOf("root c-1"), removed)
    }
}
