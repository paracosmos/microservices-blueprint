package com.matoo.user.domain.model.user

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NicknameTest {
    @Test
    fun `a nickname is trimmed and holds 1 to 50 visible characters`() {
        assertEquals("kim", Nickname.parseOrNull("  kim "))
        assertEquals("가".repeat(50), Nickname.parseOrNull("가".repeat(50)))
        assertEquals("😀".repeat(50), Nickname.parseOrNull("😀".repeat(50)), "characters, not UTF-16 units")
        assertNull(Nickname.parseOrNull("   "))
        assertNull(Nickname.parseOrNull("a".repeat(51)))
        assertNull(Nickname.parseOrNull(null))
    }

    @Test
    fun `control and invisible characters are refused`() {
        listOf("a\u0000b", "a\nb", "ad​min", "‮evil", "a­b", "﻿a", "a⁠b").forEach {
            assertNull(Nickname.parseOrNull(it), it)
        }
    }

    @Test
    fun `an OAuth member falls back to the email and then the default`() {
        assertEquals("Kim", Nickname.forOAuth("Kim", "x@example.com"))
        assertEquals("x", Nickname.forOAuth(" ", "x@example.com"))
        assertEquals(Nickname.DEFAULT, Nickname.forOAuth(null, "​@example.com"))
    }
}
