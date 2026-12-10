package com.matoo.auth.adapter.`in`.web

import org.junit.jupiter.api.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import kotlin.test.assertEquals

class JwksControllerTest {
    @Test
    fun `publishes the public half of the signing key as an RSA JWK`() {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem =
            "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(kp.private.encoded) + "\n-----END PRIVATE KEY-----\n"

        @Suppress("UNCHECKED_CAST")
        val key = (JwksController(pem, "k1").jwks()["keys"] as List<Map<String, String>>).single()

        val public = kp.public as RSAPublicKey
        assertEquals("RSA", key["kty"])
        assertEquals("RS256", key["alg"])
        assertEquals("k1", key["kid"])
        assertEquals(public.modulus, BigInteger(1, Base64.getUrlDecoder().decode(key["n"])))
        assertEquals(public.publicExponent, BigInteger(1, Base64.getUrlDecoder().decode(key["e"])))
        assertEquals(setOf("kty", "alg", "use", "kid", "n", "e"), key.keys)
    }
}
