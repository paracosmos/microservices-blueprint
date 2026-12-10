package com.matoo.auth.adapter.out.oauth.google

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.server.ResponseStatusException
import reactor.core.publisher.Mono
import tools.jackson.databind.json.JsonMapper
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GoogleOAuthStrategyAdapterTest {
    private fun idToken(claims: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        return enc.encodeToString("""{"alg":"RS256"}""".toByteArray()) + "." + enc.encodeToString(claims.toByteArray()) + ".sig"
    }

    /** A WebClient whose token endpoint answers [status] with [body]. */
    private fun adapter(
        status: Int,
        body: String,
        enabled: Boolean = true,
    ): GoogleOAuthStrategyAdapter {
        val client =
            WebClient
                .builder()
                .exchangeFunction {
                    Mono.just(
                        ClientResponse
                            .create(HttpStatusCode.valueOf(status))
                            .header("content-type", MediaType.APPLICATION_JSON_VALUE)
                            .body(body)
                            .build(),
                    )
                }.build()
        return GoogleOAuthStrategyAdapter(JsonMapper(), client, enabled, "client", "secret", "https://example.com/cb")
    }

    private fun tokens(claims: String) =
        """{"access_token":"a","id_token":"${idToken(claims)}","expires_in":3600,"token_type":"Bearer","scope":"openid"}"""

    @Test
    fun `a verified Google email signs in`() {
        val info =
            runBlocking {
                adapter(200, tokens("""{"sub":"g-1","email":"a@b.c","email_verified":true,"name":"Kim"}""")).fetchUserInfo("code", "v")
            }
        assertEquals("g-1", info.id)
        assertEquals("a@b.c", info.email)
        assertEquals("Kim", info.name)
    }

    @Test
    fun `an unverified email is refused, so it cannot reach an account with that email`() {
        val e =
            assertFailsWith<ResponseStatusException> {
                runBlocking { adapter(200, tokens("""{"sub":"g-1","email":"a@b.c","email_verified":false}""")).fetchUserInfo("code", "v") }
            }
        assertEquals(HttpStatus.UNAUTHORIZED, e.statusCode)
    }

    @Test
    fun `a rejected code is 401, not a gateway error`() {
        val e =
            assertFailsWith<ResponseStatusException> {
                runBlocking { adapter(400, """{"error":"invalid_grant"}""").fetchUserInfo("code", "v") }
            }
        assertEquals(HttpStatus.UNAUTHORIZED, e.statusCode)
    }

    @Test
    fun `disabled is 404`() {
        val e = assertFailsWith<ResponseStatusException> { runBlocking { adapter(200, "{}", enabled = false).fetchUserInfo("c", "v") } }
        assertEquals(HttpStatus.NOT_FOUND, e.statusCode)
    }
}
