package com.matoo.board.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.GlobalExceptionHandler
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import reactor.core.publisher.Flux
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Caching headers and 304 on the public post reads only, as the Rust services answer. */
class PostCacheFilterTest {
    @RestController
    class Probe {
        @GetMapping("/api/v1/posts")
        fun list() = mapOf("title" to "cat")

        @PostMapping("/api/v1/posts")
        fun create() = mapOf("title" to "created")

        @GetMapping("/api/v1/posts/missing")
        fun missing(): Map<String, String> = throw DomainException(ErrorCode.NOT_FOUND, "Post not found")

        @GetMapping("/api/v1/posts/large")
        fun large() = ByteArray(PostCacheFilter.MAX_BODY.toInt() + 1)

        @GetMapping("/api/v1/posts/stream", produces = [MediaType.TEXT_PLAIN_VALUE])
        fun stream(): Flux<String> = Flux.just("a", "b")

        @GetMapping("/api/v1/posts/search")
        fun search() = mapOf("title" to "found")

        @GetMapping("/api/v1/posts/{postId}/comments")
        fun comments(
            @PathVariable postId: String,
        ) = mapOf("postId" to postId)

        @GetMapping("/api/v1/admin/posts")
        fun admin() = mapOf("title" to "admin")
    }

    private val client =
        WebTestClient
            .bindToController(Probe())
            .controllerAdvice(GlobalExceptionHandler())
            .webFilter<WebTestClient.ControllerSpec>(PostCacheFilter())
            .build()

    private fun etag(uri: String = "/api/v1/posts"): String =
        assertNotNull(
            client
                .get()
                .uri(uri)
                .exchange()
                .returnResult(String::class.java)
                .responseHeaders
                .eTag,
        )

    @Test
    fun `anonymous reads are public with a weak etag`() {
        client
            .get()
            .uri("/api/v1/posts")
            .exchange()
            .expectStatus()
            .isOk
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, PostCacheFilter.ANONYMOUS)
            .expectHeader()
            .valueEquals(HttpHeaders.VARY, "Authorization")
            .expectHeader()
            .valueMatches(HttpHeaders.ETAG, """W/"[A-Za-z0-9_-]{22}"""")
            .expectBody()
            .json("""{"title":"cat"}""")
        client
            .get()
            .uri("/api/v1/posts/p-1/comments")
            .exchange()
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, PostCacheFilter.ANONYMOUS)
    }

    @Test
    fun `member reads are private and revalidated with the same etag`() {
        client
            .get()
            .uri("/api/v1/posts")
            .header(TraceConstants.HEADER_USER_ID, "u-1")
            .exchange()
            .expectStatus()
            .isOk
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, PostCacheFilter.MEMBER)
            .expectHeader()
            .valueEquals(HttpHeaders.VARY, "Authorization")
            .expectHeader()
            .valueEquals(HttpHeaders.ETAG, etag())
    }

    @Test
    fun `a member with a matching if-none-match gets 304 that stays private`() {
        val tag = etag()
        client
            .get()
            .uri("/api/v1/posts")
            .header(TraceConstants.HEADER_USER_ID, "u-1")
            .header(HttpHeaders.IF_NONE_MATCH, tag)
            .exchange()
            .expectStatus()
            .isNotModified
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, PostCacheFilter.MEMBER)
            .expectHeader()
            .valueEquals(HttpHeaders.ETAG, tag)
    }

    @Test
    fun `an empty user header is anonymous`() {
        client
            .get()
            .uri("/api/v1/posts")
            .header(TraceConstants.HEADER_USER_ID, "")
            .exchange()
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, PostCacheFilter.ANONYMOUS)
    }

    @Test
    fun `a matching if-none-match gets 304 without a body`() {
        val tag = etag()
        for (value in listOf(tag, "\"other\", $tag", tag.removePrefix("W/"), "*")) {
            val result =
                client
                    .get()
                    .uri("/api/v1/posts")
                    .header(HttpHeaders.IF_NONE_MATCH, value)
                    .exchange()
                    .expectStatus()
                    .isNotModified
                    .expectBody()
                    .returnResult()
            val headers = result.responseHeaders
            assertEquals(tag, headers.eTag, value)
            assertEquals(PostCacheFilter.ANONYMOUS, headers.cacheControl, value)
            assertEquals("Authorization", headers.getFirst(HttpHeaders.VARY), value)
            assertEquals(null, headers.contentType, value)
            assertTrue(result.responseBody == null || result.responseBody!!.isEmpty(), value)
        }
        client
            .get()
            .uri("/api/v1/posts")
            .header(HttpHeaders.IF_NONE_MATCH, "W/\"other\"")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .json("""{"title":"cat"}""")
    }

    @Test
    fun `writes, HEAD, errors, search and admin reads pass untouched`() {
        client
            .post()
            .uri("/api/v1/posts")
            .contentType(MediaType.APPLICATION_JSON)
            .exchange()
            .expectStatus()
            .isOk
            .expectHeader()
            .doesNotExist(HttpHeaders.ETAG)
            .expectHeader()
            .doesNotExist(HttpHeaders.CACHE_CONTROL)
        client
            .head()
            .uri("/api/v1/posts")
            .exchange()
            .expectStatus()
            .isOk
            .expectHeader()
            .doesNotExist(HttpHeaders.ETAG)
        client
            .get()
            .uri("/api/v1/posts/missing")
            .header(HttpHeaders.IF_NONE_MATCH, "*")
            .exchange()
            .expectStatus()
            .isNotFound
            .expectHeader()
            .doesNotExist(HttpHeaders.ETAG)
            .expectHeader()
            .doesNotExist(HttpHeaders.CACHE_CONTROL)
            .expectBody()
            .jsonPath("$.detail")
            .isEqualTo("Post not found")
        for (uri in listOf("/api/v1/posts/search", "/api/v1/admin/posts")) {
            client
                .get()
                .uri(uri)
                .exchange()
                .expectStatus()
                .isOk
                .expectHeader()
                .doesNotExist(HttpHeaders.ETAG)
        }
    }

    @Test
    fun `an answer of unknown size passes untouched`() {
        client
            .get()
            .uri("/api/v1/posts/stream")
            .header(HttpHeaders.IF_NONE_MATCH, "*")
            .exchange()
            .expectStatus()
            .isOk
            .expectHeader()
            .doesNotExist(HttpHeaders.ETAG)
            .expectHeader()
            .doesNotExist(HttpHeaders.CACHE_CONTROL)
            .expectBody(String::class.java)
            .isEqualTo("ab")
    }

    @Test
    fun `an answer over the size limit passes without caching headers`() {
        client
            .get()
            .uri("/api/v1/posts/large")
            .header(HttpHeaders.IF_NONE_MATCH, "*")
            .exchange()
            .expectStatus()
            .isOk
            .expectHeader()
            .contentLength(PostCacheFilter.MAX_BODY + 1)
            .expectHeader()
            .doesNotExist(HttpHeaders.ETAG)
            .expectHeader()
            .doesNotExist(HttpHeaders.CACHE_CONTROL)
    }
}
