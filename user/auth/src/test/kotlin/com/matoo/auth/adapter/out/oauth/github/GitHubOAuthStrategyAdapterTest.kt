package com.matoo.auth.adapter.out.oauth.github

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.springframework.web.server.ResponseStatusException
import reactor.core.publisher.Mono
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GitHubOAuthStrategyAdapterTest {
    private fun json(
        status: Int,
        body: String,
    ): Mono<ClientResponse> =
        Mono.just(
            ClientResponse
                .create(HttpStatusCode.valueOf(status))
                .header("content-type", MediaType.APPLICATION_JSON_VALUE)
                .body(body)
                .build(),
        )

    /** GitHub stand-ins: the token endpoint answers [token]; the API answers only the bearer token gho_test. */
    private fun adapter(
        token: String = """{"access_token":"gho_test","token_type":"bearer","scope":"user:email"}""",
        user: String = """{"id":583231,"login":"octocat","name":null}""",
        emails: String =
            """[{"email":"old@example.com","primary":false,"verified":true},""" +
                """{"email":"octo@example.com","primary":true,"verified":true}]""",
        tokenStatus: Int = 200,
        enabled: Boolean = true,
    ): GitHubOAuthStrategyAdapter {
        val oauth = WebClient.builder().exchangeFunction { json(tokenStatus, token) }.build()
        val api =
            WebClient
                .builder()
                .exchangeFunction { request: ClientRequest ->
                    when {
                        request.headers().getFirst("Authorization") != "Bearer gho_test" -> json(401, "{}")
                        request.url().path == "/user" -> json(200, user)
                        request.url().path == "/user/emails" -> json(200, emails)
                        else -> json(404, "{}")
                    }
                }.build()
        return GitHubOAuthStrategyAdapter(oauth, api, enabled, "client", "secret", "https://example.com/cb")
    }

    private fun refused(adapter: GitHubOAuthStrategyAdapter): HttpStatusCode =
        assertFailsWith<ResponseStatusException> { runBlocking { adapter.fetchUserInfo("code", "v") } }.statusCode

    @Test
    fun `signs in by the numeric id with the primary verified email`() {
        val info = runBlocking { adapter().fetchUserInfo("code", "v") }
        assertEquals("583231", info.id)
        assertEquals("octo@example.com", info.email)
        assertEquals("octocat", info.name, "the login when there is no name")
    }

    @Test
    fun `no verified primary email is 401, so it cannot reach an account with that email`() {
        val emails =
            """[{"email":"k@example.com","primary":true,"verified":false},""" +
                """{"email":"o@example.com","primary":false,"verified":true}]"""
        assertEquals(HttpStatus.UNAUTHORIZED, refused(adapter(emails = emails)))
    }

    @Test
    fun `a refused code or token is 401`() {
        assertEquals(HttpStatus.UNAUTHORIZED, refused(adapter(token = """{"error":"bad_verification_code"}""")))
        assertEquals(HttpStatus.UNAUTHORIZED, refused(adapter(tokenStatus = 400, token = "{}")))
        assertEquals(HttpStatus.UNAUTHORIZED, refused(adapter(token = """{"access_token":"gho_other"}""")))
    }

    @Test
    fun `a GitHub outage is not a refused code`() {
        assertFailsWith<WebClientResponseException> {
            runBlocking { adapter(tokenStatus = 502, token = "{}").fetchUserInfo("code", "v") }
        }
    }

    @Test
    fun `disabled is 404, and enabled without keys does not start`() {
        assertEquals(HttpStatus.NOT_FOUND, refused(adapter(enabled = false)))
        val e =
            assertFailsWith<IllegalStateException> {
                GitHubOAuthStrategyAdapter(WebClient.create(), WebClient.create(), true, "", "", "")
            }
        assertEquals(true, e.message?.contains("APP__AUTH__OAUTH__GITHUB__CLIENT_SECRET"))
    }
}
