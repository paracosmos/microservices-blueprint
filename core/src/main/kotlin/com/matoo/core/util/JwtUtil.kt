package com.matoo.core.util

import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jwts
import org.slf4j.LoggerFactory
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Date

object JwtUtil {
    private val logger = LoggerFactory.getLogger(JwtUtil::class.java)

    private val signatureAlgorithm = Jwts.SIG.ES256

    private const val KEY_PRIVATE_BEGIN = "-----BEGIN PRIVATE KEY-----"
    private const val KEY_PRIVATE_END = "-----END PRIVATE KEY-----"
    private const val KEY_PUBLIC_BEGIN = "-----BEGIN PUBLIC KEY-----"
    private const val KEY_PUBLIC_END = "-----END PUBLIC KEY-----"
    private const val EC_ALGORITHM = "EC"
    private const val EMPTY = ""

    // Key parsing surfaces many checked/runtime exceptions (spec, algorithm, decoding); they are
    // uniformly wrapped so callers see a single failure signal.
    @Suppress("TooGenericExceptionCaught", "TooGenericExceptionThrown")
    private fun getPrivateKeyFromString(privateKeyString: String): PrivateKey {
        try {
            val cleanKey =
                privateKeyString
                    .replace(KEY_PRIVATE_BEGIN, EMPTY)
                    .replace(KEY_PRIVATE_END, EMPTY)
                    .replace("\\s".toRegex(), EMPTY)
                    .trim()

            val decodedKey = Base64.getDecoder().decode(cleanKey)
            val keySpec = PKCS8EncodedKeySpec(decodedKey)
            val keyFactory = KeyFactory.getInstance(EC_ALGORITHM)
            return keyFactory.generatePrivate(keySpec)
        } catch (e: Exception) {
            throw RuntimeException(e.message, e)
        }
    }

    fun getPublicKeyFromString(
        publicKeyString: String,
        algorithm: String? = EC_ALGORITHM,
    ): PublicKey {
        val cleanKey =
            publicKeyString
                .replace(KEY_PUBLIC_BEGIN, EMPTY)
                .replace(KEY_PUBLIC_END, EMPTY)
                .replace("\\s".toRegex(), EMPTY)
                .trim()

        val decodedPublicKey = Base64.getDecoder().decode(cleanKey)
        val keySpec = X509EncodedKeySpec(decodedPublicKey)
        val keyFactory = KeyFactory.getInstance(algorithm)
        return keyFactory.generatePublic(keySpec)
    }

    fun generateToken(
        subject: String,
        privateKeyString: String,
        claims: Map<String, Any>? = null,
        ttl: Long,
        issuer: String? = null,
        audience: String? = null,
        keyId: String? = null,
    ): String {
        val sanitizedSubject = subject.trim()
        val now = Date()
        val expiryDate = Date(now.time + ttl)
        val privateKey = getPrivateKeyFromString(privateKeyString)

        return Jwts
            .builder()
            .apply { keyId?.let { header().keyId(it) } }
            .subject(sanitizedSubject)
            .apply { issuer?.let { issuer(it) } }
            .apply { audience?.let { audience().add(it) } }
            .issuedAt(now)
            .expiration(expiryDate)
            .apply {
                claims?.forEach { (key, value) ->
                    claim(key, value)
                }
            }.signWith(privateKey, signatureAlgorithm)
            .compact()
    }

    // Any parsing/verification failure means the token is invalid; catching broadly is intentional.
    @Suppress("TooGenericExceptionCaught")
    fun validateToken(
        token: String,
        publicKeyString: String,
    ): Boolean =
        try {
            val publicKey = getPublicKeyFromString(publicKeyString)
            Jwts
                .parser()
                .verifyWith(publicKey)
                .build()
                .parseSignedClaims(token)
            true
        } catch (e: Exception) {
            logger.debug("JWT validation failed: {}", e.message)
            false
        }

    fun getClaims(
        token: String,
        publicKeyString: String,
    ): Claims {
        val publicKey = getPublicKeyFromString(publicKeyString)
        return Jwts
            .parser()
            .verifyWith(publicKey)
            .build()
            .parseSignedClaims(token)
            .payload
    }
}
