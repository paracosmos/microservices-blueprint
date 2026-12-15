package com.matoo.auth.domain.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RecoveryCodesTest {
    @Test
    fun `codes are shown grouped and stored as hashes`() {
        val issued = RecoveryCodes.issue()
        assertEquals(RecoveryCodes.COUNT, issued.codes.size)
        for ((code, hash) in issued.codes.zip(issued.hashes)) {
            assertEquals(29, code.length, code)
            assertEquals(5, code.count { it == '-' }, code)
            assertEquals(64, hash.length)
            assertEquals(hash, RecoveryCodes.hashOf(code))
            assertEquals(hash, RecoveryCodes.hashOf(code.replace('-', ' ').lowercase()))
        }
        assertEquals(RecoveryCodes.COUNT, issued.hashes.toSet().size)
    }

    @Test
    fun `hashes read Crockford and match the Rust services`() {
        val typed = "0000-1111-2222-3333-4444-5555"
        // The same vector is in services/user/auth/src/mfa.rs.
        assertEquals("5a98f918a502463c646abf98530872f8b7c51434aeca871510f8c536014c4e73", RecoveryCodes.hashOf(typed))
        assertEquals(RecoveryCodes.hashOf(typed), RecoveryCodes.hashOf("oooo-iiii-2222-3333-4444-5555"))
        assertEquals(RecoveryCodes.hashOf(typed), RecoveryCodes.hashOf("OOOO-LLLL-2222-3333-4444-5555"))
        for (bad in listOf(
            "",
            "123456",
            "0000-1111-2222-3333-4444-555",
            "0000-1111-2222-3333-4444-5555-6",
            "UUUU-1111-2222-3333-4444-5555",
        )) {
            assertNull(RecoveryCodes.hashOf(bad), bad)
        }
    }
}
