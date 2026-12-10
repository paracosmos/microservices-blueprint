package com.matoo.user

import com.matoo.user.infrastructure.config.PasswordHashing
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PasswordHashingTest {
    private val hashing = PasswordHashing()

    @Test
    fun `new hashes are Argon2id PHC strings with the OWASP parameters`() {
        val hash = hashing.encode("long-enough-passphrase")!!
        assertTrue(hash.startsWith("\$argon2id\$v=19\$m=19456,t=2,p=1\$"), hash)
        assertTrue(hashing.matches("long-enough-passphrase", hash))
        assertFalse(hashing.matches("wrong", hash))
        assertFalse(hashing.upgradeEncoding(hash))
    }

    @Test
    fun `bcrypt hashes from earlier versions still verify and are marked for upgrade`() {
        val legacy = BCryptPasswordEncoder().encode("short-old-pw")
        assertTrue(hashing.matches("short-old-pw", legacy))
        assertTrue(hashing.upgradeEncoding(legacy))
        assertFalse(hashing.matches("x", null))
        assertEquals(false, hashing.upgradeEncoding(null))
    }
}
