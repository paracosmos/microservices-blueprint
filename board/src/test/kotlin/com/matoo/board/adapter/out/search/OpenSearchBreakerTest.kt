package com.matoo.board.adapter.out.search

import com.matoo.board.application.port.out.SearchUnavailableException
import com.matoo.board.infrastructure.search.SearchBreaker
import com.matoo.board.infrastructure.search.SearchProperties
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientRequestException
import reactor.core.publisher.Mono
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.time.Duration
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the search circuit counts: timeouts, connection errors, 5xx and 429; never another 4xx. */
class OpenSearchBreakerTest {
    private var searches = 0

    /** How the fake engine answers `_search`; the alias checks always find the aliases. */
    private var answer: () -> Mono<ClientResponse> = { ok() }

    private val client =
        WebClient
            .builder()
            .exchangeFunction { req ->
                if (req.method() == HttpMethod.HEAD) {
                    Mono.just(ClientResponse.create(HttpStatus.OK).build())
                } else {
                    searches++
                    answer()
                }
            }.build()

    private fun ok() =
        Mono.just(
            ClientResponse
                .create(HttpStatus.OK)
                .header("content-type", "application/json")
                .body("""{"hits":{"total":{"value":1},"hits":[{"_id":"p1"}]}}""")
                .build(),
        )

    private fun status(code: HttpStatus) = Mono.just(ClientResponse.create(code).body("""{"error":{"reason":"r"}}""").build())

    private val breaker =
        CircuitBreaker.of(
            "search-test",
            CircuitBreakerConfig
                .custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(60f)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(1)
                .build(),
        )

    private val searchBreaker = SearchBreaker(breaker, Duration.ofSeconds(30))

    private fun adapter(timeoutMs: Long = 5_000) =
        OpenSearchAdapter(client, SearchProperties(enabled = true, timeoutMs = timeoutMs), searchBreaker)

    private val adapter = adapter()

    private suspend fun search(on: OpenSearchAdapter = adapter) = on.search(SearchText.parse("cat"), PageQuery.of(), DateRange.ALL)

    private fun failed(on: OpenSearchAdapter = adapter): SearchUnavailableException =
        assertFailsWith<SearchUnavailableException> { runBlocking { search(on) } }

    @Test
    fun `a 4xx is not counted`() {
        answer = { status(HttpStatus.BAD_REQUEST) }
        repeat(3) { assertFalse(failed().failure) }
        assertEquals(0, breaker.metrics.numberOfBufferedCalls)
        assertEquals(CircuitBreaker.State.CLOSED, breaker.state)
        assertEquals(3, searches)
    }

    @Test
    fun `a 5xx and a timeout open the circuit, which then refuses without calling the engine`() {
        answer = { status(HttpStatus.SERVICE_UNAVAILABLE) }
        assertTrue(failed().failure)
        answer = { Mono.never() }
        // The call that opens the circuit is an engine error: no Retry-After.
        val opening = failed(adapter(timeoutMs = 50))
        assertTrue(opening.failure)
        assertNull(opening.retryAfter)
        assertEquals(CircuitBreaker.State.OPEN, breaker.state)
        val refused = failed()
        assertEquals(OpenSearchAdapter.CIRCUIT_OPEN, refused.message)
        assertFalse(refused.failure)
        val wait = assertNotNull(refused.retryAfter)
        assertTrue(wait > Duration.ofSeconds(29) && wait <= Duration.ofSeconds(30), "$wait")
        assertEquals(2, searches)
    }

    @Test
    fun `a failed half-open probe is an engine error, the next call a refusal`() {
        breaker.transitionToOpenState()
        breaker.transitionToHalfOpenState()
        answer = { status(HttpStatus.BAD_GATEWAY) }
        val probe = failed()
        assertTrue(probe.failure)
        assertNull(probe.retryAfter)
        assertEquals(CircuitBreaker.State.OPEN, breaker.state)
        assertNotNull(failed().retryAfter)
    }

    @Test
    fun `another exception gives the half-open call back`() {
        breaker.transitionToOpenState()
        breaker.transitionToHalfOpenState()
        answer = { Mono.error(IllegalStateException("bug")) }
        assertFailsWith<IllegalStateException> { runBlocking { search() } }
        answer = { ok() }
        assertEquals(listOf("p1") to 1L, runBlocking { search() })
    }

    @Test
    fun `an answer cut while its body is read is counted`() {
        ServerSocket(0, 0, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) { cutAnswers(server) }
            val engine = WebClient.builder().baseUrl("http://127.0.0.1:${server.localPort}/").build()
            val cut =
                assertFailsWith<SearchUnavailableException> {
                    runBlocking { search(OpenSearchAdapter(engine, SearchProperties(enabled = true), searchBreaker)) }
                }
            assertTrue(cut.failure, "${cut.message} ${cut.cause}")
            assertEquals(1, breaker.metrics.numberOfFailedCalls)
        }
    }

    /** Answers HEAD with 200 and anything else with a header promising more body than it sends before closing. */
    private fun cutAnswers(server: ServerSocket) {
        while (!server.isClosed) {
            val socket = runCatching { server.accept() }.getOrNull() ?: return
            socket.use {
                val input = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val head = generateSequence { input.readLine() }.takeWhile { line -> line.isNotEmpty() }.toList()
                val length = head.firstOrNull { line -> line.startsWith("content-length:", ignoreCase = true) }
                repeat(length?.substringAfter(':')?.trim()?.toInt() ?: 0) { input.read() }
                val answer =
                    if (head.first().startsWith("HEAD")) {
                        "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    } else {
                        "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 100\r\n\r\n{\"hits\""
                    }
                it.getOutputStream().apply {
                    write(answer.toByteArray(Charsets.ISO_8859_1))
                    flush()
                }
            }
        }
    }

    @Test
    fun `a 429 and a connection error are counted, a success is not a failure`() {
        answer = { ok() }
        assertEquals(listOf("p1") to 1L, runBlocking { search() })
        answer = { status(HttpStatus.TOO_MANY_REQUESTS) }
        assertTrue(failed().failure)
        val refused = WebClientRequestException(RuntimeException("refused"), HttpMethod.POST, URI("http://e/"), HttpHeaders())
        answer = { Mono.error(refused) }
        failed().let { assertTrue(it.failure, "${it.message} ${it.cause}") }
        assertEquals(2, breaker.metrics.numberOfFailedCalls)
        assertEquals(1, breaker.metrics.numberOfSuccessfulCalls)
    }

    @Test
    fun `a cancelled search gives its half-open call back`() {
        breaker.transitionToOpenState()
        breaker.transitionToHalfOpenState()
        answer = { Mono.never() }
        runBlocking {
            val slow = async(start = CoroutineStart.UNDISPATCHED) { search() }
            yield()
            slow.cancelAndJoin()
        }
        answer = { ok() }
        assertEquals(listOf("p1") to 1L, runBlocking { search() })
        assertEquals(CircuitBreaker.State.CLOSED, breaker.state)
    }

    @Test
    fun `without a breaker every search reaches the engine`() {
        val plain = OpenSearchAdapter(client, SearchProperties(enabled = true))
        answer = { status(HttpStatus.SERVICE_UNAVAILABLE) }
        repeat(3) {
            assertFailsWith<SearchUnavailableException> {
                runBlocking {
                    plain.search(
                        SearchText.parse("x"),
                        PageQuery.of(),
                        DateRange.ALL,
                    )
                }
            }
        }
        assertEquals(3, searches)
    }
}
