package com.matoo.user.domain.model.recovery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Checks RecoveryCode's pure domain logic (no Spring/JPA).
 *
 * - generate: the requested length and the Crockford Base32 alphabet (without the confusable I,L,O,U)
 * - hash: deterministic for the same input + SHA-256 (64 hex) + different hashes for different inputs
 * - matches: right answer matches, wrong does not, case-sensitive (normalization is the service's job)
 */
class RecoveryCodeTest {
    private val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toSet()

    @Test
    fun `generate produces a code of the requested length`() {
        assertEquals(8, RecoveryCode.generate(8).length)
        assertEquals(1, RecoveryCode.generate(1).length)
        assertEquals(16, RecoveryCode.generate(16).length)
    }

    @Test
    fun `generate uses only Crockford Base32 characters without confusables`() {
        // Generate many times and check for alphabet violations (random sample).
        repeat(200) {
            val code = RecoveryCode.generate(8)
            assertTrue(code.all { it in alphabet }, "unexpected char in $code")
            // Confusable characters must never appear.
            assertTrue(code.none { it in "ILOU" }, "confusable char in $code")
        }
    }

    @Test
    fun `generate rejects a non-positive length`() {
        assertFailsWith<IllegalArgumentException> { RecoveryCode.generate(0) }
        assertFailsWith<IllegalArgumentException> { RecoveryCode.generate(-1) }
    }

    @Test
    fun `hash is deterministic and produces a 43-char base64url SHA-256`() {
        val h1 = RecoveryCode.hash("ABCD1234")
        val h2 = RecoveryCode.hash("ABCD1234")

        assertEquals(h1, h2, "same input must hash identically")
        assertEquals(43, h1.length, "SHA-256 base64url without padding is 43 chars")
        assertTrue(h1.all { it.isLetterOrDigit() || it == '-' || it == '_' }, "base64url only")
    }

    @Test
    fun `hash differs for different inputs`() {
        assertFalse(RecoveryCode.hash("ABCD1234") == RecoveryCode.hash("ABCD1235"))
    }

    @Test
    fun `matches is true for the correct code and false otherwise`() {
        val raw = "ABCD1234"
        val stored = RecoveryCode.hash(raw)

        assertTrue(RecoveryCode.matches(raw, stored))
        assertFalse(RecoveryCode.matches("WRONG567", stored))
        // Hash matching is case-sensitive (the application service normalizes to upper case).
        assertFalse(RecoveryCode.matches("abcd1234", stored))
    }
}
