package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.board.application.port.`in`.CommentUseCase
import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.board.application.port.`in`.PostUseCase
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.exception.ServiceUnavailableException
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import com.matoo.core.support.query.Sort
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** HTTP shape of the posts API: status codes, JSON field names and epoch-ms times. */
class PostControllerTest {
    private val at = Instant.ofEpochMilli(1_700_000_000_000)
    private val post =
        PostView(
            id = "p-1",
            authorId = "u-1",
            authorNickname = "kim",
            authorAvatarUrl = PHOTO,
            title = "t",
            content = "c",
            createdAt = at,
            likeCount = 3,
        )

    // What the query side returns; the fake commands write here, as the shared database would.
    private val views = mutableMapOf(post.id to post)
    private val commentViews = mutableMapOf("c-1" to CommentView("c-1", "p-1", "u-2", null, null, "nice", at))
    private var lastRange: DateRange? = null
    private var lastPostSort: Sort<PostSort>? = null
    private var lastCommentSort: Sort<CommentSort>? = null
    private var deleted: Pair<String, String>? = null

    private val queries =
        object : BoardQueryUseCase {
            override suspend fun listPosts(
                page: PageQuery,
                createdAt: DateRange,
                sort: Sort<PostSort>,
            ): Page<PostView> {
                lastRange = createdAt
                lastPostSort = sort
                return Page(listOf(post), page, 1)
            }

            override suspend fun getPost(postId: String): PostView = views.getValue(postId)

            override suspend fun getComment(commentId: String): CommentView = commentViews.getValue(commentId)

            override suspend fun likedPosts(
                userId: String,
                postIds: List<String>,
            ): List<String> = emptyList()

            override suspend fun listComments(
                postId: String,
                page: PageQuery,
                sort: Sort<CommentSort>,
            ): Page<CommentView> {
                lastCommentSort = sort
                return Page(commentViews.values.filter { it.postId == postId }, page, 1)
            }
        }

    private val posts =
        object : PostUseCase {
            override suspend fun create(
                userId: String,
                title: String,
                content: String,
            ): String {
                views["p-2"] = post.copy(id = "p-2", authorId = userId, authorNickname = null, title = title)
                return "p-2"
            }

            override suspend fun update(
                postId: String,
                userId: String,
                title: String,
                content: String,
            ) {
                views[postId] = views.getValue(postId).copy(title = title)
            }

            override suspend fun delete(
                postId: String,
                userId: String,
            ) {
                deleted = postId to userId
            }
        }

    private val comments =
        object : CommentUseCase {
            override suspend fun addComment(
                postId: String,
                userId: String,
                content: String,
            ): String {
                commentViews["c-9"] = CommentView("c-9", postId, userId, null, null, content, at)
                return "c-9"
            }

            override suspend fun deleteComment(
                postId: String,
                commentId: String,
                userId: String,
            ) {
                deletedComment = listOf(postId, commentId, userId)
            }
        }

    private var deletedComment: List<String>? = null

    private var searchDown = false
    private var searchRefused = false
    private var searches = 0

    private val search =
        object : PostSearchUseCase {
            override suspend fun search(
                text: SearchText,
                page: PageQuery,
                createdAt: DateRange,
            ): Page<PostView> {
                searches++
                lastRange = createdAt
                if (searchDown) throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "search is unavailable")
                if (searchRefused) throw ServiceUnavailableException(30, "search is unavailable")
                return Page(listOf(post.copy(title = text.value)), page, 1)
            }
        }

    private val client =
        WebTestClient
            .bindToController(PostController(queries, posts, comments, search))
            .controllerAdvice(GlobalExceptionHandler())
            .webFilter<WebTestClient.ControllerSpec>(PostCacheFilter())
            .build()

    private fun read(
        uri: String,
        member: Boolean,
    ): Pair<HttpHeaders, ByteArray?> {
        val request = client.get().uri(uri)
        if (member) request.header(TraceConstants.HEADER_USER_ID, "u-9")
        val result =
            request
                .exchange()
                .expectStatus()
                .isOk
                .expectBody()
                .returnResult()
        return result.responseHeaders to result.responseBody
    }

    @Test
    fun `reads answer members and guests alike and a new nickname changes the etag`() {
        for (uri in listOf("/api/v1/posts", "/api/v1/posts/p-1", "/api/v1/posts/p-1/comments")) {
            val (guest, guestBody) = read(uri, member = false)
            val (member, memberBody) = read(uri, member = true)
            assertContentEquals(guestBody, memberBody, "$uri: the body never depends on the caller")
            assertEquals(guest.eTag, member.eTag, uri)
            assertEquals(PostCacheFilter.ANONYMOUS, guest.cacheControl, uri)
            assertEquals(PostCacheFilter.MEMBER, member.cacheControl, uri)
        }
        val before = read("/api/v1/posts/p-1", member = false).first.eTag
        views[post.id] = post.copy(authorNickname = "lee")
        val after = read("/api/v1/posts/p-1", member = false).first.eTag
        assertNotEquals(before, after, "a new nickname is a new representation")
        views[post.id] = post.copy(authorNickname = "lee", likeCount = 4)
        assertNotEquals(after, read("/api/v1/posts/p-1", member = false).first.eTag, "a new like count is a new representation")
    }

    @Test
    fun `list is a page of posts with author and epoch-ms time`() {
        client
            .get()
            .uri("/api/v1/posts")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.items[0].id")
            .isEqualTo("p-1")
            .jsonPath("$.items[0].authorId")
            .isEqualTo("u-1")
            .jsonPath("$.items[0].authorAvatarUrl")
            .isEqualTo(PHOTO)
            .jsonPath("$.items[0].authorNickname")
            .isEqualTo("kim")
            .jsonPath("$.items[0].createdAt")
            .isEqualTo(1_700_000_000_000)
            .jsonPath("$.items[0].likeCount")
            .isEqualTo(3)
            .jsonPath("$.page")
            .isEqualTo(0)
            .jsonPath("$.size")
            .isEqualTo(20)
            .jsonPath("$.totalElements")
            .isEqualTo(1)
        assertNull(lastRange?.startInclusive)
        assertNull(lastRange?.endExclusive)
    }

    @Test
    fun `dates become a range and bad paging is 400`() {
        client
            .get()
            .uri("/api/v1/posts?from=2026-01-01")
            .exchange()
            .expectStatus()
            .isOk
        assertEquals(Instant.parse("2026-01-01T00:00:00Z"), lastRange?.startInclusive)

        client
            .get()
            .uri("/api/v1/posts?from=&to=")
            .exchange()
            .expectStatus()
            .isOk
        refused("/api/v1/posts?size=101", "size must be between 0 and 100")
        refused("/api/v1/posts?page=1001", "page must be between 0 and 1000")
        refused("/api/v1/posts/p-1/comments?size=101", "size must be between 0 and 100")
        client
            .get()
            .uri("/api/v1/posts?size=abc")
            .exchange()
            .expectStatus()
            .isBadRequest
        refused("/api/v1/posts?from=2026-02-01&to=2026-01-01", "from must not be after to")
        refused("/api/v1/posts?from=2026-2-1", "dates use YYYY-MM-DD")
    }

    @Test
    fun `posts are newest first and comments oldest first unless sort says otherwise`() {
        fun get(uri: String) =
            client
                .get()
                .uri(uri)
                .exchange()
                .expectStatus()
                .isOk

        for ((query, want) in listOf(
            "" to Sort.desc(PostSort.CREATED_AT),
            "?sort=" to Sort.desc(PostSort.CREATED_AT),
            "?sort=createdAt,asc" to Sort.asc(PostSort.CREATED_AT),
        )) {
            get("/api/v1/posts$query")
            assertEquals(want, lastPostSort, query)
        }
        get("/api/v1/posts/p-1/comments")
        assertEquals(Sort.asc(CommentSort.CREATED_AT), lastCommentSort)
        get("/api/v1/posts/p-1/comments?sort=createdAt,desc")
        assertEquals(Sort.desc(CommentSort.CREATED_AT), lastCommentSort)
        for (list in listOf("/api/v1/posts", "/api/v1/posts/p-1/comments")) {
            refused("$list?sort=title,asc", "sort must be <field>,asc or <field>,desc; fields: createdAt")
        }
    }

    private fun refused(
        uri: String,
        detail: String,
    ) {
        client
            .get()
            .uri(uri)
            .exchange()
            .expectStatus()
            .isBadRequest
            .expectBody()
            .jsonPath("$.detail")
            .isEqualTo(detail)
    }

    @Test
    fun `a post and its comments are public`() {
        client
            .get()
            .uri("/api/v1/posts/p-1")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.title")
            .isEqualTo("t")
            .jsonPath("$.likeCount")
            .isEqualTo(3)
        client
            .get()
            .uri("/api/v1/posts/p-1/comments")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.items[0].body")
            .isEqualTo("nice")
            .jsonPath("$.items[0].authorId")
            .isEqualTo("u-2")
    }

    @Test
    fun `a member creates a post with 201`() {
        client
            .post()
            .uri("/api/v1/posts")
            .header(TraceConstants.HEADER_USER_ID, "u-2")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"title":"hello","content":"c"}""")
            .exchange()
            .expectStatus()
            .isCreated
            .expectBody()
            .jsonPath("$.id")
            .isEqualTo("p-2")
            .jsonPath("$.authorId")
            .isEqualTo("u-2")
            .jsonPath("$.title")
            .isEqualTo("hello")
    }

    @Test
    fun `an edit answers with the post as now stored`() {
        client
            .put()
            .uri("/api/v1/posts/p-1")
            .header(TraceConstants.HEADER_USER_ID, "u-1")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"title":"edited","content":"c"}""")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.title")
            .isEqualTo("edited")
            .jsonPath("$.authorNickname")
            .isEqualTo("kim")
    }

    @Test
    fun `a member comments with 201 and deletes with 204`() {
        client
            .post()
            .uri("/api/v1/posts/p-1/comments")
            .header(TraceConstants.HEADER_USER_ID, "u-2")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"body":"nice"}""")
            .exchange()
            .expectStatus()
            .isCreated
            .expectBody()
            .jsonPath("$.id")
            .isEqualTo("c-9")
            .jsonPath("$.body")
            .isEqualTo("nice")
            .jsonPath("$.authorNickname")
            .doesNotExist()

        client
            .delete()
            .uri("/api/v1/posts/p-1")
            .header(TraceConstants.HEADER_USER_ID, "u-1")
            .exchange()
            .expectStatus()
            .isNoContent
            .expectBody()
            .isEmpty
        assertEquals("p-1" to "u-1", deleted)
    }

    @Test
    fun `a member deletes a comment with 204, nobody without a token`() {
        val uri = "/api/v1/posts/p-1/comments/c-1"
        client
            .delete()
            .uri(uri)
            .exchange()
            .expectStatus()
            .isUnauthorized
        assertNull(deletedComment)
        client
            .delete()
            .uri(uri)
            .header("X-User-Id", "u-2")
            .exchange()
            .expectStatus()
            .isNoContent
        assertEquals(listOf("p-1", "c-1", "u-2"), deletedComment)
    }

    @Test
    fun `writes without a member are 401`() {
        client
            .post()
            .uri("/api/v1/posts")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"title":"t","content":"c"}""")
            .exchange()
            .expectStatus()
            .isUnauthorized
        client
            .delete()
            .uri("/api/v1/posts/p-1")
            .exchange()
            .expectStatus()
            .isUnauthorized
        client
            .put()
            .uri("/api/v1/posts/p-1")
            .header(TraceConstants.HEADER_USER_ID, " ")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"title":"t","content":"c"}""")
            .exchange()
            .expectStatus()
            .isUnauthorized
        assertNull(deleted)
    }

    @Test
    fun `search is a page of posts with author nicknames, not taken for a post id`() {
        client
            .get()
            .uri("/api/v1/posts/search?q=hello&size=5")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.items[0].id")
            .isEqualTo("p-1")
            .jsonPath("$.items[0].title")
            .isEqualTo("hello")
            .jsonPath("$.items[0].authorNickname")
            .isEqualTo("kim")
            .jsonPath("$.items[0].likeCount")
            .isEqualTo(3)
            .jsonPath("$.size")
            .isEqualTo(5)
    }

    @Test
    fun `search takes the same dates as the list`() {
        client
            .get()
            .uri("/api/v1/posts/search?q=x&from=2026-01-01&to=2026-01-31")
            .exchange()
            .expectStatus()
            .isOk
        assertEquals(Instant.parse("2026-01-01T00:00:00Z"), lastRange?.startInclusive)
        assertEquals(Instant.parse("2026-02-01T00:00:00Z"), lastRange?.endExclusive)
    }

    @Test
    fun `an encoded spelling of the search path is not served`() {
        client
            .get()
            .uri(java.net.URI.create("/api/v1/posts/%73earch?q=x"))
            .exchange()
            .expectStatus()
            .isNotFound
    }

    @Test
    fun `search without q is 400 and with the engine down is 503`() {
        refused("/api/v1/posts/search", "q must be 1 to 100 characters")
        refused("/api/v1/posts/search?q= ", "q must be 1 to 100 characters")
        refused("/api/v1/posts/search?q=x&to=2026-13-01", "dates use YYYY-MM-DD")
        assertEquals(0, searches)
        searchDown = true
        client
            .get()
            .uri("/api/v1/posts/search?q=x")
            .exchange()
            .expectStatus()
            .isEqualTo(503)
            .expectHeader()
            .doesNotExist(HttpHeaders.RETRY_AFTER)
    }

    @Test
    fun `a refusal of the open search circuit is the same 503 problem with Retry-After`() {
        searchRefused = true
        client
            .get()
            .uri("/api/v1/posts/search?q=x")
            .exchange()
            .expectStatus()
            .isEqualTo(503)
            .expectHeader()
            .valueEquals(HttpHeaders.RETRY_AFTER, "30")
            .expectBody()
            .jsonPath("$.status")
            .isEqualTo(503)
            .jsonPath("$.title")
            .isEqualTo("Service Unavailable")
            .jsonPath("$.detail")
            .isEqualTo("search is unavailable")
    }

    private companion object {
        const val PHOTO = "https://photos.test/kim"
    }
}
