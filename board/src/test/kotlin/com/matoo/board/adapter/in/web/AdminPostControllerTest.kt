package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.model.AdminPost
import com.matoo.board.application.model.AdminPostSummary
import com.matoo.board.application.model.PostFilter
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostStatus
import com.matoo.board.application.model.ReasonCount
import com.matoo.board.application.port.`in`.AdminPostUseCase
import com.matoo.board.application.port.`in`.ContentAuditUseCase
import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.Reason
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** The administrators' post API shape shared with the Rust service. */
class AdminPostControllerTest {
    private val at = Instant.ofEpochMilli(1_800_000_000_000)
    private val calls = mutableListOf<String>()
    private var filter: PostFilter? = null

    private val posts =
        object : AdminPostUseCase {
            override suspend fun search(
                adminId: String,
                filter: PostFilter,
                page: PageQuery,
                sort: Sort<PostSort>,
            ): Page<AdminPostSummary> {
                this@AdminPostControllerTest.filter = filter
                return Page(listOf(get(adminId, "p-1").summary), page, 1)
            }

            override suspend fun get(
                adminId: String,
                postId: String,
            ) = AdminPost(
                AdminPostSummary(postId, "kim", null, "title", at, hiddenAt = at, openReports = 2),
                "text",
                listOf(ReasonCount("spam", 2)),
            )

            override suspend fun edit(
                adminId: String,
                postId: String,
                title: String,
                content: String,
            ) = record("edit $adminId $postId $title $content", postId)

            override suspend fun hide(
                adminId: String,
                postId: String,
                reason: Reason,
            ) = record("hide $adminId $postId ${reason.value}", postId)

            override suspend fun unhide(
                adminId: String,
                postId: String,
                reason: Reason,
            ) = record("unhide $adminId $postId ${reason.value}", postId)

            override suspend fun dismissReports(
                adminId: String,
                postId: String,
                reason: Reason,
            ) = record("reports/dismiss $adminId $postId ${reason.value}", postId)

            override suspend fun remove(
                adminId: String,
                postId: String,
            ) = record("remove $adminId $postId", postId)

            private fun record(
                call: String,
                postId: String,
            ) {
                if (postId != "p-1") throw DomainException(ErrorCode.NOT_FOUND)
                calls += call
            }
        }

    private val audit =
        ContentAuditUseCase { adminId, _, page ->
            Page(listOf(AuditEntry(adminId, "post.hide", "p-1", mapOf("reason" to "spam"), "e", at)), page, 1)
        }

    private val client =
        WebTestClient
            .bindToController(AdminPostController(posts), AdminContentAuditController(audit))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    private fun call(
        method: HttpMethod,
        path: String,
        body: String? = null,
        userId: String? = "root",
        role: String? = "admin",
    ) = client
        .method(method)
        .uri("/api/v1/admin/$path")
        .headers { headers ->
            userId?.let { headers.set("X-User-Id", it) }
            role?.let { headers.set("X-User-Role", it) }
        }.apply { body?.let { contentType(MediaType.APPLICATION_JSON).bodyValue(it) } }
        .exchange()

    @Test
    fun `the list and a post carry their states`() {
        call(HttpMethod.GET, "posts?status=hidden&authorId=&q=tit&from=2026-12-01&sort=createdAt,asc")
            .expectStatus()
            .isOk
            .expectBody()
            .json(
                """{"items":[{"id":"p-1","authorId":"kim","authorNickname":null,"title":"title","createdAt":1800000000000,
                    "hiddenAt":1800000000000,"deletedAt":null,"openReports":2}],"page":0,"size":20,"totalElements":1}""",
            ).jsonPath("$.items[0].content")
            .doesNotExist()
        assertEquals(listOf(PostStatus.HIDDEN, null, "tit"), filter?.let { listOf(it.status, it.authorId, it.title?.value) })
        assertEquals(false, filter?.reported)
        call(HttpMethod.GET, "posts?reported=true").expectStatus().isOk
        assertEquals(true, filter?.reported)
        call(HttpMethod.GET, "posts?reported=false").expectStatus().isBadRequest
        call(HttpMethod.GET, "posts/p-1")
            .expectStatus()
            .isOk
            .expectBody()
            .json(
                """{"id":"p-1","content":"text","createdAt":1800000000000,"hiddenAt":1800000000000,"deletedAt":null,
                    "openReports":2,"reportReasons":[{"reason":"spam","count":2}]}""",
            )
        call(HttpMethod.GET, "posts?status=gone")
            .expectStatus()
            .isBadRequest
            .expectBody()
            .jsonPath("$.detail")
            .isEqualTo("status must be one of: visible, hidden, deleted")
    }

    @Test
    fun `an edit passes the title and content on`() {
        val body = """{"title":"new","content":"text"}"""
        call(HttpMethod.PUT, "posts/p-1", body).expectStatus().isNoContent
        assertEquals(listOf("edit root p-1 new text"), calls)
        call(HttpMethod.PUT, "posts/p-1", "{}").expectStatus().isBadRequest
        call(HttpMethod.PUT, "posts/none", body).expectStatus().isNotFound
        call(HttpMethod.PUT, "posts/p-1", """{"title":" ","content":"c"}""", role = null).expectStatus().isForbidden
    }

    @Test
    fun `hiding needs a reason, removing does not`() {
        for (change in listOf("hide", "unhide", "reports/dismiss")) {
            call(HttpMethod.POST, "posts/p-1/$change", """{"reason":" spam "}""").expectStatus().isNoContent
            assertEquals("$change root p-1 spam", calls.removeLast())
            call(HttpMethod.POST, "posts/p-1/$change", "{}").expectStatus().isBadRequest
            call(HttpMethod.POST, "posts/none/$change", """{"reason":"spam"}""").expectStatus().isNotFound
        }
        call(HttpMethod.DELETE, "posts/p-1").expectStatus().isNoContent
        assertEquals(listOf("remove root p-1"), calls)
        call(HttpMethod.DELETE, "posts/none").expectStatus().isNotFound
    }

    @Test
    fun `the audit log shows the detail as an object`() {
        call(HttpMethod.GET, "audit/content?targetId=p-1")
            .expectStatus()
            .isOk
            .expectBody()
            .json("""{"items":[{"id":"e","actorId":"root","action":"post.hide","targetType":"post","detail":{"reason":"spam"}}]}""")
    }

    @Test
    fun `every path needs a token with the admin role`() {
        val reason = """{"reason":"spam"}"""
        for ((method, path, body) in listOf(
            Triple(HttpMethod.GET, "posts", null),
            Triple(HttpMethod.GET, "posts/none", null),
            Triple(HttpMethod.PUT, "posts/none", """{"title":"t","content":"c"}"""),
            Triple(HttpMethod.POST, "posts/none/hide", reason),
            Triple(HttpMethod.POST, "posts/none/unhide", reason),
            Triple(HttpMethod.POST, "posts/none/reports/dismiss", reason),
            Triple(HttpMethod.DELETE, "posts/none", null),
            Triple(HttpMethod.GET, "audit/content", null),
        )) {
            call(method, path, body, userId = null).expectStatus().isUnauthorized
            call(method, path, body, role = null).expectStatus().isForbidden
        }
        assertEquals(emptyList(), calls)
    }
}
