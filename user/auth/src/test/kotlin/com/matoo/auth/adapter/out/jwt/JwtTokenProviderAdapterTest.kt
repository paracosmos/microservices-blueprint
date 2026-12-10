package com.matoo.auth.adapter.out.jwt

import com.matoo.auth.domain.model.Member
import com.matoo.core.util.JwtUtil
import org.junit.jupiter.api.Test
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class JwtTokenProviderAdapterTest {
    private val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val pem =
        "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(keyPair.private.encoded) + "\n-----END PRIVATE KEY-----"
    private val adapter = JwtTokenProviderAdapter(pem, "blueprint-auth", "blueprint", "k1", 900)

    @Test
    fun `access tokens carry the Rust claims and role only for admins`() {
        val admin = adapter.issue(Member("m-1", "admin"))
        assertEquals(900, admin.expiresIn)
        val claims = JwtUtil.getClaims(admin.token, keyPair.public)
        assertEquals("m-1", claims.subject)
        assertEquals("blueprint-auth", claims.issuer)
        assertEquals(setOf("blueprint"), claims.audience)
        assertEquals("admin", claims["role"])
        assertNotNull(claims.id)
        assertNull(claims["email"])
        assertEquals(900, (claims.expiration.time - claims.issuedAt.time) / 1000)

        assertNull(JwtUtil.getClaims(adapter.issue(Member("m-2")).token, keyPair.public)["role"])
        val payload = String(Base64.getUrlDecoder().decode(admin.token.split(".")[1]))
        assertEquals(true, payload.contains("\"aud\":\"blueprint\""), "aud is a single string, as in Rust")
    }
}
