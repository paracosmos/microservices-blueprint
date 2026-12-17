package com.matoo.core.support.query

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals

class SearchTextTest {
    @Test
    fun `the text is trimmed and counted in characters, not UTF-16 units`() {
        assertEquals("cat", SearchText.parse("  cat ").value)
        SearchText.parse("🐈".repeat(100))
    }

    @Test
    fun `blank or too long text is 400`() {
        for (raw in listOf("", "   ", "a".repeat(101))) {
            val e = assertThrows<DomainException> { SearchText.parse(raw) }

            assertEquals(ErrorCode.BAD_REQUEST, e.errorCode)
            assertEquals("q must be 1 to 100 characters", e.message)
        }
    }
}
