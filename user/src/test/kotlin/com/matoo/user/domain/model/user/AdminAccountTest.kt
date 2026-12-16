package com.matoo.user.domain.model.user

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdminAccountTest {
    @Test
    fun `emails need a local part and a dotted domain`() {
        listOf("root@example.com", "a.b+c@sub.example.org").forEach { assertTrue(AdminAccount.isEmail(it), it) }
        listOf("", "root", "@example.com", "root@localhost", "root@.example.com", "root@example.", "a b@example.com")
            .forEach { assertFalse(AdminAccount.isEmail(it), it) }
        assertTrue(AdminAccount.isEmail("a".repeat(242) + "@example.com"))
        assertFalse(AdminAccount.isEmail("a".repeat(243) + "@example.com"))
    }

    @Test
    fun `passwords are 15 to 128 characters, counted as code points`() {
        assertFalse(AdminAccount.isPassword("a".repeat(14)))
        assertTrue(AdminAccount.isPassword("a".repeat(15)))
        assertTrue(AdminAccount.isPassword("😀".repeat(128)))
        assertFalse(AdminAccount.isPassword("a".repeat(129)))
    }
}
