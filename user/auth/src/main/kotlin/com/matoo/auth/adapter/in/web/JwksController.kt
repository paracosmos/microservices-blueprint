package com.matoo.auth.adapter.`in`.web

import com.matoo.core.util.JwtUtil
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.beans.factory.annotation.Value
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigInteger
import java.security.interfaces.RSAPublicKey
import java.util.Base64

/**
 * Publishes the signing key's public half as a JWK Set (RFC 7517) so the edge proxy can verify
 * tokens without holding a copy of the key. It is derived from `APP__AUTH__JWT__PRIVATE_KEY_PEM`.
 */
@Hidden
@RestController
class JwksController(
    @Value("\${jwt.private-key}") privateKeyPem: String,
    @Value("\${jwt.key-id}") keyId: String,
) {
    private val jwks: Map<String, Any> =
        mapOf("keys" to listOf(toJwk(JwtUtil.publicKey(JwtUtil.privateKey(privateKeyPem)) as RSAPublicKey, keyId)))

    @GetMapping("/.well-known/jwks.json")
    fun jwks(): Map<String, Any> = jwks

    private fun toJwk(
        key: RSAPublicKey,
        keyId: String,
    ): Map<String, String> =
        mapOf(
            "kty" to "RSA",
            "alg" to "RS256",
            "use" to "sig",
            "kid" to keyId,
            "n" to base64Url(key.modulus),
            "e" to base64Url(key.publicExponent),
        )

    // RFC 7518 6.3.1: unsigned big-endian, without the sign byte BigInteger may add.
    private fun base64Url(value: BigInteger): String {
        val raw = value.toByteArray()
        val bytes = if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
