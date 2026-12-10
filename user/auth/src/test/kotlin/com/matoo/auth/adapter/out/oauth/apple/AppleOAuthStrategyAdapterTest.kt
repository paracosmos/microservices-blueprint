package com.matoo.auth.adapter.out.oauth.apple

import io.jsonwebtoken.Jwts
import org.junit.jupiter.api.Test
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppleOAuthStrategyAdapterTest {
    private val keyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val pem =
        "-----BEGIN PRIVATE KEY-----\\n" + Base64.getEncoder().encodeToString(keyPair.private.encoded) +
            "\\n-----END PRIVATE KEY-----"

    private fun adapter(
        enabled: Boolean = true,
        key: String = pem,
    ) = AppleOAuthStrategyAdapter(
        JsonMapper(),
        WebClient.create(),
        enabled,
        "TEAM123",
        "KEY123",
        "com.example.web",
        key,
        "https://example.com/callback",
    )

    private fun idToken(claims: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        return enc.encodeToString("""{"alg":"RS256"}""".toByteArray()) + "." + enc.encodeToString(claims.toByteArray()) + ".sig"
    }

    @Test
    fun `client secret is an ES256 JWT for Apple signed with the p8 key`() {
        val now = Instant.now()
        val secret = adapter().clientSecret(keyPair.private, now)

        val jws =
            Jwts
                .parser()
                .verifyWith(keyPair.public)
                .build()
                .parseSignedClaims(secret)
        assertEquals("KEY123", jws.header.keyId)
        assertEquals("TEAM123", jws.payload.issuer)
        assertEquals("com.example.web", jws.payload.subject)
        assertEquals(setOf("https://appleid.apple.com"), jws.payload.audience)
        assertEquals(now.epochSecond + 300, jws.payload.expiration.time / 1000)
    }

    @Test
    fun `id token claims are checked for issuer, audience and expiry`() {
        val now = Instant.ofEpochSecond(1_000)
        val ok =
            """{"iss":"https://appleid.apple.com","aud":"com.example.web","sub":"s1","exp":2000,""" +
                """"email":"a@b.c","email_verified":"true"}"""

        assertEquals("s1", adapter().checkedClaims(idToken(ok), now).sub)
        assertFailsWith<ResponseStatusException> {
            adapter().checkedClaims(idToken(ok.replace("com.example.web", "other")), now)
        }
        assertFailsWith<ResponseStatusException> { adapter().checkedClaims(idToken(ok), Instant.ofEpochSecond(3_000)) }
    }

    @Test
    fun `enabled without a key stops startup, disabled needs nothing`() {
        val e = assertFailsWith<IllegalStateException> { adapter(key = "") }
        assertEquals(true, e.message!!.contains("APP__AUTH__OAUTH__APPLE__PRIVATE_KEY_PEM"))
        adapter(enabled = false, key = "")
    }
}
