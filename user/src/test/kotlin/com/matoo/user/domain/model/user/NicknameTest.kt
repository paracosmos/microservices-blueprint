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
        val hidden = listOf(0x0000, 0x000A, 0x200B, 0x202E, 0x00AD, 0xFEFF, 0x2060, 0x3164, 0x2800, 0xFE0F, 0xE0041, 0x1D173)
        hidden.map { "a" + Character.toString(it) + "b" }.forEach {
            assertNull(Nickname.parseOrNull(it), it)
        }
    }

    @Test
    fun `an OAuth member takes the provider name or the default, never the email`() {
        assertEquals("Kim", Nickname.forOAuth("Kim"))
        assertEquals(Nickname.DEFAULT, Nickname.forOAuth(" "))
        assertEquals(Nickname.DEFAULT, Nickname.forOAuth(null))
    }
}
