package com.matoo.board.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import org.reactivestreams.Publisher
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DataBufferUtils
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.server.reactive.ServerHttpResponse
import org.springframework.http.server.reactive.ServerHttpResponseDecorator
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import java.security.MessageDigest
import java.util.Base64

/**
 * Caching headers and 304 for the public post reads and a member's likes (RFC 9111, RFC 9110 conditional requests), as the
 * Rust services. Anonymous answers are public for a short while, members' are private and revalidated; a post read's body
 * never depends on the caller.
 */
@Component
class PostCacheFilter : WebFilter {
    override fun filter(
        exchange: ServerWebExchange,
        chain: WebFilterChain,
    ): Mono<Void> {
        val request = exchange.request
        if (request.method != HttpMethod.GET || !isPostRead(request.path.value())) return chain.filter(exchange)
        val member = !request.headers.getFirst(TraceConstants.HEADER_USER_ID).isNullOrEmpty()
        val ifNoneMatch =
            request.headers
                .getOrEmpty(HttpHeaders.IF_NONE_MATCH)
                .joinToString(",")
                .ifEmpty { null }
        val response = Conditional(exchange.response, if (member) MEMBER else ANONYMOUS, ifNoneMatch)
        return chain.filter(exchange.mutate().response(response).build())
    }

    private class Conditional(
        delegate: ServerHttpResponse,
        private val cacheControl: String,
        private val ifNoneMatch: String?,
    ) : ServerHttpResponseDecorator(delegate) {
        override fun writeWith(body: Publisher<out DataBuffer>): Mono<Void> {
            // Decided before joining, so a body of unknown or large size is never consumed here; no status yet means 200.
            if ((statusCode ?: HttpStatus.OK) != HttpStatus.OK || headers.contentLength !in 0..MAX_BODY) {
                return super.writeWith(body)
            }
            return DataBufferUtils.join(body).flatMap { joined ->
                val etag = etag(joined)
                headers.set(HttpHeaders.CACHE_CONTROL, cacheControl)
                headers.set(HttpHeaders.VARY, VARY)
                headers.set(HttpHeaders.ETAG, etag)
                if (ifNoneMatch != null && matches(ifNoneMatch, etag)) {
                    DataBufferUtils.release(joined)
                    notModified(etag)
                } else {
                    super.writeWith(Mono.just(joined))
                }
            }
        }

        // 304 with the validators and caching headers only (RFC 9110 15.4.5).
        private fun notModified(etag: String): Mono<Void> {
            headers.clear()
            headers.set(HttpHeaders.ETAG, etag)
            headers.set(HttpHeaders.CACHE_CONTROL, cacheControl)
            headers.set(HttpHeaders.VARY, VARY)
            statusCode = HttpStatus.NOT_MODIFIED
            return setComplete()
        }
    }

    companion object {
        /** Anonymous reads: 30 seconds fresh, then up to 30 more served while revalidated. */
        const val ANONYMOUS = "public, max-age=30, stale-while-revalidate=30"

        /** Member reads: stored by the client only and revalidated every time. */
        const val MEMBER = "private, no-cache"

        /** Answers of unknown size or a larger Content-Length pass without caching headers. */
        const val MAX_BODY = 8L * 1024 * 1024

        private const val VARY = "Authorization"
        private const val POSTS = "/api/v1/posts"
        private const val ME_LIKES = "/api/v1/me/likes"
        private const val ETAG_BYTES = 16
        private val READ = Regex("""^$POSTS(/[^/]+(/comments)?)?$""")

        private fun isPostRead(path: String) = path == ME_LIKES || (path != "$POSTS/search" && READ.matches(path))

        // Weak, since equal content does not promise equal bytes (RFC 9110 8.8.1).
        private fun etag(body: DataBuffer): String {
            val digest = MessageDigest.getInstance("SHA-256")
            body.readableByteBuffers().use { buffers -> buffers.forEach(digest::update) }
            val tag = Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest().copyOf(ETAG_BYTES))
            return "W/\"$tag\""
        }

        // Weak comparison of If-None-Match against the tag (RFC 9110 13.1.2).
        private fun matches(
            ifNoneMatch: String,
            etag: String,
        ): Boolean {
            fun opaque(tag: String) = tag.trim().removePrefix("W/")
            val ours = opaque(etag)
            return ifNoneMatch.split(',').map(String::trim).any { it == "*" || opaque(it) == ours }
        }
    }
}
