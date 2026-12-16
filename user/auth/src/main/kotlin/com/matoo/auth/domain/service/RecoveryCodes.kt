package com.matoo.auth.domain.service

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Single-use recovery codes (OWASP Multifactor Authentication Cheat Sheet): 24 Crockford Base32 symbols,
 * 120 random bits, shown as `XXXX-XXXX-XXXX-XXXX-XXXX-XXXX`. Only the SHA-256 is stored: a look-up secret of
 * 112 bits or more may be kept with a plain approved hash (NIST SP 800-63B). The same rules and test vector as
 * the Rust auth module (services/user/auth/src/mfa.rs).
 */
object RecoveryCodes {
    /** Codes issued at a time. */
    const val COUNT = 10
    private const val LENGTH = 24
    private const val GROUP = 4
    private const val BYTE_MASK = 0xff

    /** Crockford Base32: no I, L, O or U. 32 divides 256, so a random byte picks a symbol without bias. */
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val random = SecureRandom()

    /** New codes, grouped for reading, with their hashes in the same order. */
    data class Issued(
        val codes: List<String>,
        val hashes: List<String>,
    ) {
        override fun toString(): String = "Issued(codes=***, count=${codes.size})"
    }

    fun issue(): Issued {
        val plain =
            List(COUNT) {
                val bytes = ByteArray(LENGTH).also(random::nextBytes)
                bytes.joinToString("") { ALPHABET[(it.toInt() and BYTE_MASK) % ALPHABET.length].toString() }
            }
        return Issued(plain.map { it.chunked(GROUP).joinToString("-") }, plain.map(::sha256Hex))
    }

    /**
     * Hex SHA-256 of a code as typed: case, spaces and hyphens do not matter, and O, I and L read as 0, 1 and 1.
     * Null when it is not shaped like a recovery code.
     */
    fun hashOf(typed: String): String? {
        val plain =
            typed
                .filter { it != '-' && it != ' ' }
                .uppercase()
                .map {
                    when (it) {
                        'O' -> '0'
                        'I', 'L' -> '1'
                        else -> it
                    }
                }.joinToString("")
        if (plain.length != LENGTH || !plain.all { it in ALPHABET }) return null
        return sha256Hex(plain)
    }

    private fun sha256Hex(plain: String): String =
        MessageDigest.getInstance("SHA-256").digest(plain.toByteArray()).joinToString("") { "%02x".format(it) }
}
