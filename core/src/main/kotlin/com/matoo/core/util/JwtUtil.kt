package com.matoo.core.util

import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jwts
import org.slf4j.LoggerFactory
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.PublicKey
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.Date

/**
 * RS256 tokens signed with one PKCS#8 PEM private key, the same key format as the Rust services
 * (`APP__AUTH__JWT__PRIVATE_KEY_PEM`, made by scripts/gen-jwt-keys.sh). The public key is derived
 * from the private key, so there is one secret.
 */
object JwtUtil {
    private val logger = LoggerFactory.getLogger(JwtUtil::class.java)

    private val signatureAlgorithm = Jwts.SIG.RS256

    private const val RSA = "RSA"

    /**
     * Reads a PKCS#8 PEM. Literal `\n` (how a PEM arrives in an environment variable) counts as
     * a line break. The header lines are optional.
     */
    fun privateKey(pem: String): PrivateKey {
        val body =
            pem
                .replace("\\n", "\n")
                .lines()
                .filterNot { it.startsWith("-----") }
                .joinToString("")
                .replace("\\s".toRegex(), "")
        return KeyFactory.getInstance(RSA).generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(body)))
    }

    /** The public half of an RSA private key (its modulus and public exponent). */
    fun publicKey(privateKey: PrivateKey): PublicKey {
        val key = privateKey as RSAPrivateCrtKey
        return KeyFactory.getInstance(RSA).generatePublic(RSAPublicKeySpec(key.modulus, key.publicExponent))
    }

    fun generateToken(
        subject: String,
        privateKey: PrivateKey,
        claims: Map<String, Any>? = null,
        ttl: Long,
        issuer: String? = null,
        audience: String? = null,
        keyId: String? = null,
    ): String {
        val now = Date()
        return Jwts
            .builder()
            .apply { keyId?.let { header().keyId(it) } }
            .subject(subject.trim())
            .apply { issuer?.let { issuer(it) } }
            .apply { audience?.let { audience().single(it) } }
            .issuedAt(now)
            .expiration(Date(now.time + ttl))
            .apply { claims?.forEach { (key, value) -> claim(key, value) } }
            .signWith(privateKey, signatureAlgorithm)
            .compact()
    }

    // Any parsing/verification failure means the token is invalid; catching broadly is intentional.
    @Suppress("TooGenericExceptionCaught")
    fun validateToken(
        token: String,
        publicKey: PublicKey,
    ): Boolean =
        try {
            getClaims(token, publicKey)
            true
        } catch (e: Exception) {
            logger.debug("JWT validation failed: {}", e.message)
            false
        }

    fun getClaims(
        token: String,
        publicKey: PublicKey,
    ): Claims =
        Jwts
            .parser()
            .verifyWith(publicKey)
            .build()
            .parseSignedClaims(token)
            .payload
}
