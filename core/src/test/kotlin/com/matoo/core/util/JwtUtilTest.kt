package com.matoo.core.util

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pure unit test (no Spring): checks JwtUtil's create/validate round trip and its defensive behaviour.
 *
 * ES256 keys are generated at runtime, with no network or files. JwtUtil.getPublicKeyFromString/
 * getPrivateKeyFromString strip the PEM header and whitespace before Base64 decoding,
 * so raw Base64 without a header (X509 public / PKCS8 private) works as is.
 */
class JwtUtilTest {
    private val ttl = 60 * 1000L // 1 minute

    private fun generateKeyPair(): KeyPair =
        KeyPairGenerator
            .getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()

    private fun KeyPair.publicPem(): String = Base64.getEncoder().encodeToString(public.encoded)

    private fun KeyPair.privatePem(): String = Base64.getEncoder().encodeToString(private.encoded)

    @Test
    fun `generate then validate round-trips true`() {
        val kp = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = kp.privatePem(), ttl = ttl)

        assertTrue(JwtUtil.validateToken(token, kp.publicPem()))
    }

    @Test
    fun `expired token is rejected`() {
        val kp = generateKeyPair()
        // Negative ttl -> a token that already expired
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = kp.privatePem(), ttl = -1000L)

        assertFalse(JwtUtil.validateToken(token, kp.publicPem()))
    }

    @Test
    fun `tampered token is rejected`() {
        val kp = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = kp.privatePem(), ttl = ttl)

        val parts = token.split(".")
        val tampered = parts[0] + "." + parts[1].dropLast(2) + "XX" + "." + parts[2]

        assertFalse(JwtUtil.validateToken(tampered, kp.publicPem()))
    }

    @Test
    fun `token signed by another key is rejected`() {
        val keyA = generateKeyPair()
        val keyB = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = keyA.privatePem(), ttl = ttl)

        // Signed with keyA but verified with keyB's public key -> signature mismatch
        assertFalse(JwtUtil.validateToken(token, keyB.publicPem()))
    }

    @Test
    fun `getClaims extracts subject and custom claim`() {
        val kp = generateKeyPair()
        val token =
            JwtUtil.generateToken(
                subject = "user-42",
                privateKeyString = kp.privatePem(),
                claims = mapOf("email" to "user@example.com"),
                ttl = ttl,
            )

        val claims = JwtUtil.getClaims(token, kp.publicPem())

        assertEquals("user-42", claims.subject)
        assertEquals("user@example.com", claims["email"])
    }

    @Test
    fun `invalid PEM makes key parsing fail and validateToken false`() {
        val kp = generateKeyPair()
        val token = JwtUtil.generateToken(subject = "user-1", privateKeyString = kp.privatePem(), ttl = ttl)

        // getPublicKeyFromString propagates the exception on bad input (no try/catch).
        assertFails { JwtUtil.getPublicKeyFromString("not-a-valid-base64-!!!") }
        // validateToken catches the parse exception internally and returns false.
        assertFalse(JwtUtil.validateToken(token, "not-a-valid-base64-!!!"))
    }
}
