package com.matoo.core.audit

import com.matoo.core.support.exception.DomainException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReasonTest {
    @Test
    fun `a reason is trimmed and bounded`() {
        assertEquals("spam", Reason.parse("  spam ").value)
        assertEquals(500, Reason.parse("가".repeat(500)).value.length)
        for (bad in listOf("", "   ", "가".repeat(501))) {
            assertEquals("reason must be 1 to 500 characters", assertFailsWith<DomainException> { Reason.parse(bad) }.message)
        }
    }
}
