package com.matoo.board.domain

import com.matoo.board.domain.model.BoardText
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals

class BoardTextTest {
    @Test
    fun `text is trimmed and limits count code points`() {
        assertEquals("hi", BoardText.title("  hi "))
        assertEquals(200, BoardText.title("가".repeat(200)).length)
        // One emoji is two UTF-16 units but one character.
        assertEquals(400, BoardText.title("😀".repeat(200)).length)
        assertEquals(2_000, BoardText.comment("a".repeat(2_000)).length)
    }

    @Test
    fun `blank or too long text is 400`() {
        listOf<() -> String>(
            { BoardText.title("   ") },
            { BoardText.title("a".repeat(201)) },
            { BoardText.content("a".repeat(20_001)) },
            { BoardText.comment("") },
            { BoardText.comment("a".repeat(2_001)) },
        ).forEach { call ->
            assertEquals(ErrorCode.BAD_REQUEST, assertThrows<DomainException> { call() }.errorCode)
        }
    }
}
