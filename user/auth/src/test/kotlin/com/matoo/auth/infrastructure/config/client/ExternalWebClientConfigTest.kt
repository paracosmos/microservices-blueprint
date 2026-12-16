package com.matoo.auth.infrastructure.config.client

import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatusCode
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExternalWebClientConfigTest {
    private val sent = mutableListOf<ClientRequest>()
    private val config =
        ExternalWebClientConfig(
            WebClient.builder().exchangeFunction { request ->
                sent += request
                Mono.just(ClientResponse.create(HttpStatusCode.valueOf(204)).build())
            },
        )

    private fun call(client: WebClient): ClientRequest {
        client
            .get()
            .uri("/x")
            .retrieve()
            .toBodilessEntity()
            .block()
        return sent.last()
    }

    @Test
    fun `each provider client keeps its own base URL and headers`() {
        val api = call(config.githubApiWebClient("https://api.github.test"))
        val google = call(config.googleOAuthWebClient("https://oauth2.google.test"))
        val github = call(config.githubOAuthWebClient("https://github.test"))

        assertEquals("api.github.test", api.url().host)
        assertEquals("microservices-blueprint", api.headers().getFirst(HttpHeaders.USER_AGENT))
        assertEquals("application/vnd.github+json", api.headers().getFirst(HttpHeaders.ACCEPT))
        assertNull(api.headers().getFirst(HttpHeaders.CONTENT_TYPE))
        assertEquals("application/x-www-form-urlencoded", google.headers().getFirst(HttpHeaders.CONTENT_TYPE))
        assertNull(google.headers().getFirst(HttpHeaders.USER_AGENT), "the API client's headers stay its own")
        assertEquals("github.test", github.url().host)
        assertNull(github.headers().getFirst("X-GitHub-Api-Version"))
    }

    @Test
    fun `provider calls give up after ten seconds`() {
        assertEquals(Duration.ofSeconds(10), ExternalWebClientConfig.PROVIDER_TIMEOUT)
    }
}
