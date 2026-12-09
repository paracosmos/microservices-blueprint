package com.matoo.auth.adapter.`in`.web

import com.matoo.core.util.JwtUtil
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.beans.factory.annotation.Value
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigInteger
import java.security.interfaces.ECPublicKey
import java.util.Base64

/**
 * Publishes the access-token public key as a JWK Set (RFC 7517) so the edge
 * proxy can verify tokens without holding a copy of the key. Only the public
 * half is served; it changes when JWT_ACCESS_PUBLIC_KEY changes.
 */
@Hidden
@RestController
class JwksController(
    @Value("\${jwt.access.public-key}") publicKey: String,
    @Value("\${jwt.key-id}") keyId: String,
) {
    private val jwks: Map<String, Any> = mapOf("keys" to listOf(toJwk(publicKey, keyId)))

    @GetMapping("/.well-known/jwks.json")
    fun jwks(): Map<String, Any> = jwks

    private fun toJwk(
        pem: String,
        keyId: String,
    ): Map<String, String> {
        val key = JwtUtil.getPublicKeyFromString(pem) as ECPublicKey
        return mapOf(
            "kty" to "EC",
            "crv" to "P-256",
            "alg" to "ES256",
            "use" to "sig",
            "kid" to keyId,
            "x" to coordinate(key.w.affineX),
            "y" to coordinate(key.w.affineY),
        )
    }

    // RFC 7518 6.2.1.2: a P-256 coordinate is exactly 32 bytes, big-endian, unsigned.
    private fun coordinate(value: BigInteger): String {
        val raw = value.toByteArray()
        val fixed = ByteArray(P256_COORDINATE_BYTES)
        val length = minOf(raw.size, P256_COORDINATE_BYTES)
        System.arraycopy(raw, raw.size - length, fixed, P256_COORDINATE_BYTES - length, length)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(fixed)
    }

    private companion object {
        const val P256_COORDINATE_BYTES = 32
    }
}
