package com.matoo.board.adapter.`in`.web

import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.board.application.service.BoardQueryService
import com.matoo.board.application.service.post.PostLikeService
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.board.testsupport.FakePostLikePort
import com.matoo.core.constant.IdType
import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.testsupport.NoopTxExecutor
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.test.web.reactive.server.WebTestClient
import kotlin.test.Test
import kotlin.test.assertEquals

/** HTTP shape of likes: status codes, Retry-After for a busy post, and the rules of the liked-posts query. */
class LikeControllerTest {
    private val likes = FakePostLikePort(visible = setOf("p-1", "p-2"), hidden = setOf("p-hidden"))

    /** The query side sees the likes of visible posts. */
    private val reads =
        object : PostReadPort {
            override fun findLikedPostIds(
                userId: IdType,
                postIds: Collection<IdType>,
            ): List<IdType> = likes.rows.filter { it.second == userId && it.first in postIds && likes.isVisible(it.first) }.map { it.first }

            override fun findPost(postId: IdType): PostView? = error("unused")

            override fun postExists(postId: IdType): Boolean = error("unused")

            override fun findPosts(
                page: PageQuery,
                createdAt: DateRange,
                sort: Sort<PostSort>,
            ): List<PostView> = error("unused")

            override fun countPosts(createdAt: DateRange): Long = error("unused")

            override fun findComment(commentId: IdType): CommentView? = error("unused")

            override fun findComments(
                postId: IdType,
                page: PageQuery,
                sort: Sort<CommentSort>,
            ): List<CommentView> = error("unused")

            override fun countComments(postId: IdType): Long = error("unused")

            override fun findPostsByIds(ids: Collection<IdType>): List<PostView> = error("unused")

            override fun findPostsAfter(
                after: IdType?,
                limit: Int,
            ): List<PostView> = error("unused")
        }

    private val client =
        WebTestClient
            .bindToController(
                LikeController(BoardQueryService(reads, NoopTxExecutor()), PostLikeService(likes, FakeMemberPort(), NoopTxExecutor())),
            ).controllerAdvice(GlobalExceptionHandler())
            .webFilter<WebTestClient.ControllerSpec>(PostCacheFilter())
            .build()

    private fun call(
        method: String,
        uri: String,
        member: String? = "u-1",
    ): WebTestClient.ResponseSpec {
        val request = client.method(HttpMethod.valueOf(method)).uri(uri)
        if (member != null) request.header(TraceConstants.HEADER_USER_ID, member)
        return request.exchange()
    }

    @Test
    fun `likes are idempotent and answer 204 both ways`() {
        repeat(2) { call("PUT", "/api/v1/posts/p-1/like").expectStatus().isNoContent }
        assertEquals(1L, likes.counts["p-1"])
        repeat(2) { call("DELETE", "/api/v1/posts/p-1/like").expectStatus().isNoContent }
        assertEquals(0L, likes.counts["p-1"])
        call("DELETE", "/api/v1/posts/p-2/like").expectStatus().isNoContent
        assertEquals(null, likes.counts["p-2"], "nothing to take back changes nothing")
    }

    @Test
    fun `a like needs an active member and a visible post`() {
        likes.add("p-hidden", "u-1")
        for ((request, status) in listOf(
            Triple("PUT", "/api/v1/posts/p-1/like", null) to 401,
            Triple("PUT", "/api/v1/posts/p-1/like", "") to 401,
            Triple("DELETE", "/api/v1/posts/p-1/like", null) to 401,
            Triple("PUT", "/api/v1/posts/p-1/like", FakeMemberPort.WITHDRAWN) to 403,
            Triple("DELETE", "/api/v1/posts/p-1/like", FakeMemberPort.WITHDRAWN) to 403,
            Triple("PUT", "/api/v1/posts/missing/like", "u-1") to 404,
            Triple("DELETE", "/api/v1/posts/missing/like", "u-1") to 404,
            Triple("PUT", "/api/v1/posts/${"p".repeat(37)}/like", "u-1") to 404,
            Triple("PUT", "/api/v1/posts/p-hidden/like", "u-2") to 404,
            // A like of a post hidden since can still be taken back, once.
            Triple("DELETE", "/api/v1/posts/p-hidden/like", "u-1") to 204,
            Triple("DELETE", "/api/v1/posts/p-hidden/like", "u-1") to 404,
        )) {
            val (method, uri, member) = request
            call(method, uri, member).expectStatus().isEqualTo(status)
        }
    }

    @Test
    fun `a busy post answers 503 with Retry-After, an unanswered member check without`() {
        for (method in listOf("PUT", "DELETE")) {
            call(method, "/api/v1/posts/${FakePostLikePort.BUSY}/like")
                .expectStatus()
                .isEqualTo(503)
                .expectHeader()
                .valueEquals(HttpHeaders.RETRY_AFTER, "1")
                .expectBody()
                .jsonPath("$.status")
                .isEqualTo(503)
            call(method, "/api/v1/posts/p-1/like", FakeMemberPort.DOWN)
                .expectStatus()
                .isEqualTo(503)
                .expectHeader()
                .doesNotExist(HttpHeaders.RETRY_AFTER)
        }
    }

    @Test
    fun `liked posts come in the order asked, each once, and privately`() {
        for (post in listOf("p-1", "p-2", "p-hidden")) likes.add(post, "u-1")
        likes.add("p-1", "u-2")

        call("GET", "/api/v1/me/likes?postIds=p-2, missing,p-1,p-2,p-hidden")
            .expectStatus()
            .isOk
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, PostCacheFilter.MEMBER)
            .expectBody()
            .json("""{"postIds":["p-2","p-1"]}""", true)
        call("GET", "/api/v1/me/likes?postIds=p-2", member = "u-2")
            .expectBody()
            .json("""{"postIds":[]}""", true)
    }

    @Test
    fun `liked posts need a member and between one and 50 different ids`() {
        val fifty = (1..50).joinToString(",") { "p$it" }
        call("GET", "/api/v1/me/likes?postIds=p-1", member = null).expectStatus().isUnauthorized
        for (query in listOf("", "?postIds=", "?postIds=,", "?postIds=$fifty,p51")) {
            call("GET", "/api/v1/me/likes$query").expectStatus().isBadRequest
        }
        call("GET", "/api/v1/me/likes?postIds=$fifty,$fifty").expectStatus().isOk
    }
}
