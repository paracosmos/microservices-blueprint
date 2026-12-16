package com.matoo.user.domain.model.recovery

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Pure domain logic for the single-use verification code that restores a withdrawn account.
 *
 * Handles only code generation, hashing and matching, with no Spring/JPA dependency. Storage (TTL, attempt counter) and
 * sending belong to the adapter and the application service.
 *
 * - Code format: drawn with SecureRandom from Crockford Base32 (without the confusable I, L, O, U).
 *   The alphabet size 32 divides 256, so the byte modulo is uniform (no modulo bias).
 * - Stored as a SHA-256 hash (base64url without padding, as the Rust services), not the plain code.
 * - Matching uses MessageDigest.isEqual for a constant-time comparison, reducing the timing side channel.
 */
object RecoveryCode {
    // Crockford Base32: digits 0-9 plus upper-case letters without I, L, O, U, 32 characters.
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    // Mask that widens a signed Byte to 0..255.
    private const val BYTE_MASK = 0xFF

    private val secureRandom = SecureRandom()

    fun generate(length: Int): String {
        require(length > 0) { "recovery code length must be positive" }
        val buffer = ByteArray(length)
        secureRandom.nextBytes(buffer)
        val sb = StringBuilder(length)
        for (b in buffer) {
            sb.append(ALPHABET[(b.toInt() and BYTE_MASK) % ALPHABET.length])
        }
        return sb.toString()
    }

    fun hash(raw: String): String {
        val digest =
            MessageDigest
                .getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun matches(
        raw: String,
        storedHash: String,
    ): Boolean {
        val computed = hash(raw).toByteArray(Charsets.UTF_8)
        val stored = storedHash.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(computed, stored)
    }
}
