package com.matoo.user.adapter.out.client

import com.matoo.user.domain.model.notification.EmailMessage
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.web.reactive.function.client.WebClient
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ResendEmailClientAdapterTest {
    private var status = 200
    private var answer = """{"id":"1"}"""
    private var headers: Map<String, List<String>> = emptyMap()
    private lateinit var sent: JsonNode
    private val redirected = AtomicInteger()

    /** A local stand-in for the Resend API; a redirect leads to a page that answers 200. */
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/emails") { exchange ->
                headers = exchange.requestHeaders.toMap()
                sent = JsonMapper.shared().readTree(exchange.requestBody.readBytes())
                exchange.responseHeaders.add("Location", "/elsewhere")
                val body = answer.toByteArray()
                exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            createContext("/elsewhere") { exchange ->
                redirected.incrementAndGet()
                exchange.sendResponseHeaders(200, -1)
                exchange.close()
            }
            start()
        }

    private val message = EmailMessage(to = "kim@example.com", subject = "계정 복구 코드", body = "<b>AB12CD34</b>", isHtml = true)

    @AfterEach
    fun stop() = server.stop(0)

    private fun adapter(
        port: Int = server.address.port,
        timeout: Duration = Duration.ofSeconds(5),
    ) = ResendEmailClientAdapter(WebClient.builder(), "re_secret", FROM, "http://127.0.0.1:$port/emails", timeout)

    @Test
    fun `resend gets the documented request`() =
        runBlocking {
            adapter().send(message)
            assertEquals(listOf("Bearer re_secret"), headers["Authorization"])
            assertEquals(listOf("blueprint-user"), headers["User-agent"])
            assertEquals(FROM, sent["from"].asString())
            assertEquals("kim@example.com", sent["to"].asString())
            assertEquals("계정 복구 코드", sent["subject"].asString())
            assertEquals("<b>AB12CD34</b>", sent["html"].asString())
        }

    @Test
    fun `a failure names the error but no secret or recipient`() =
        runBlocking {
            for ((code, body, expected) in listOf(
                Triple(422, """{"name":"validation_error","message":"kim@example.com is bad"}""", "422 validation_error"),
                Triple(429, """{"name":"daily_quota_exceeded","message":"x"}""", "429 daily_quota_exceeded"),
                Triple(400, """{"name":"kim@example.com"}""", "400"),
                Triple(500, "kim@example.com", "500"),
                Triple(302, "", "302"),
            )) {
                status = code
                answer = body
                val error = assertFailsWith<IllegalStateException> { adapter().send(message) }
                assertEquals("Resend answered $expected", error.message)
            }
            assertEquals(0, redirected.get(), "redirects are not followed")
        }

    @Test
    fun `a server that does not answer is given up`() =
        runBlocking {
            // Connections wait in its backlog and are never answered.
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { silent ->
                val error =
                    withTimeout(5_000) {
                        assertFailsWith<IllegalStateException> { adapter(silent.localPort, Duration.ofMillis(50)).send(message) }
                    }
                assertContains(error.message.orEmpty(), "did not answer")
                assertFalse("kim@example.com" in error.toString())
            }
        }

    private companion object {
        const val FROM = "Blueprint <no-reply@example.com>"
    }
}
