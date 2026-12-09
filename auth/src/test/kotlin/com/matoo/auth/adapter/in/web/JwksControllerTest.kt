package com.matoo.auth.adapter.`in`.web

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class JwksControllerTest {
    // P-256 public key from the RFC 7515 / jwt.io ES256 example; its JWK x and y are published.
    private val publicKey =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEEVs/o5+uQbTjL3chynL4wXgUg2R9q9UU8I5mEovUf86QZ7kOBIjJwqnzD1omageEHWwHdBO6B+dFabmdT9POxg=="

    @Test
    fun `publishes the access key as an EC P-256 JWK`() {
        @Suppress("UNCHECKED_CAST")
        val key = (JwksController(publicKey, "k1").jwks()["keys"] as List<Map<String, String>>).single()

        assertEquals("EC", key["kty"])
        assertEquals("P-256", key["crv"])
        assertEquals("ES256", key["alg"])
        assertEquals("k1", key["kid"])
        assertEquals("EVs_o5-uQbTjL3chynL4wXgUg2R9q9UU8I5mEovUf84", key["x"])
        assertEquals("kGe5DgSIycKp8w9aJmoHhB1sB3QTugfnRWm5nU_TzsY", key["y"])
    }
}
