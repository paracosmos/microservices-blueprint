package com.matoo.core.util

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pure unit test (no Spring): checks JwtUtil's create/validate round trip and its defensive behaviour.
 * RSA keys are generated at runtime, with no network or files.
 */
class JwtUtilTest {
    private val ttl = 60 * 1000L // 1 minute

    private fun generateKeyPair(): KeyPair =
        KeyPairGenerator
            .getInstance("RSA")
            .apply { initialize(2048) }
            .generateKeyPair()

    // A PKCS#8 PEM on one line with literal \n, as it arrives in an environment variable.
    private fun KeyPair.privatePem(): String =
        "-----BEGIN PRIVATE KEY-----\\n" +
            Base64
                .getEncoder()
                .encodeToString(private.encoded)
                .chunked(64)
                .joinToString("\\n") +
            "\\n-----END PRIVATE KEY-----\\n"

    @Test
    fun `a PEM with literal line breaks parses and yields the matching public key`() {
        val kp = generateKeyPair()
        val key = JwtUtil.privateKey(kp.privatePem())

        assertEquals(kp.public, JwtUtil.publicKey(key))
    }

    @Test
    fun `generate then validate round-trips true`() {
        val kp = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKey = kp.private, ttl = ttl)

        assertTrue(JwtUtil.validateToken(token, kp.public))
    }

    @Test
    fun `expired token is rejected`() {
        val kp = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKey = kp.private, ttl = -1000L)

        assertFalse(JwtUtil.validateToken(token, kp.public))
    }

    @Test
    fun `tampered token is rejected`() {
        val kp = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKey = kp.private, ttl = ttl)

        val parts = token.split(".")
        val tampered = parts[0] + "." + parts[1].dropLast(2) + "XX" + "." + parts[2]

        assertFalse(JwtUtil.validateToken(tampered, kp.public))
    }

    @Test
    fun `token signed by another key is rejected`() {
        val token = JwtUtil.generateToken(subject = "user-1", privateKey = generateKeyPair().private, ttl = ttl)

        assertFalse(JwtUtil.validateToken(token, generateKeyPair().public))
    }

    @Test
    fun `getClaims extracts subject and custom claim`() {
        val kp = generateKeyPair()
        val token =
            JwtUtil.generateToken(
                subject = "user-42",
                privateKey = kp.private,
                claims = mapOf("email" to "user@example.com"),
                ttl = ttl,
            )

        val claims = JwtUtil.getClaims(token, kp.public)

        assertEquals("user-42", claims.subject)
        assertEquals("user@example.com", claims["email"])
    }

    @Test
    fun `an invalid PEM fails to parse`() {
        assertFails { JwtUtil.privateKey("not-a-valid-base64-!!!") }
    }
}
