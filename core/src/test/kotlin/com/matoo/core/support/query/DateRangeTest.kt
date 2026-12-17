package com.matoo.core.support.query

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DateRangeTest {
    @Test
    fun `from maps to the start of its UTC day and to maps to the start of the next`() {
        val range = DateRange.parse("2026-02-27", "2026-02-28")

        assertEquals(Instant.parse("2026-02-27T00:00:00Z"), range.startInclusive)
        assertEquals(Instant.parse("2026-03-01T00:00:00Z"), range.endExclusive)
    }

    @Test
    fun `an absent or empty side is open`() {
        for (absent in listOf(null, "")) {
            val range = DateRange.parse(absent, absent)

            assertNull(range.startInclusive)
            assertNull(range.endExclusive)
        }
    }

    @Test
    fun `one day and the edge years are accepted`() {
        val range = DateRange.parse("0000-01-01", "9999-12-30")

        assertEquals(Instant.parse("0000-01-01T00:00:00Z"), range.startInclusive)
        assertEquals(Instant.parse("9999-12-31T00:00:00Z"), range.endExclusive)
        DateRange.parse("2026-09-17", "2026-09-17")
    }

    @Test
    fun `from after to is 400`() {
        val e = assertThrows<DomainException> { DateRange.parse("2026-09-18", "2026-09-17") }

        assertEquals(ErrorCode.BAD_REQUEST, e.errorCode)
        assertEquals("from must not be after to", e.message)
    }

    @ParameterizedTest
    @ValueSource(strings = ["2026-9-17", "20260917", "2026-02-29", "2026-13-01", "+2026-01-01", "-2026-01-01", " 2026-01-01", "today"])
    fun `anything but a real date is 400 on either side`(raw: String) {
        for ((from, to) in listOf(raw to null, null to raw)) {
            val e = assertThrows<DomainException> { DateRange.parse(from, to) }

            assertEquals(ErrorCode.BAD_REQUEST, e.errorCode)
            assertEquals("dates use YYYY-MM-DD", e.message)
        }
    }

    @Test
    fun `the last day of year 9999 has no next day, so it is refused as an end only`() {
        assertEquals("dates use YYYY-MM-DD", assertThrows<DomainException> { DateRange.parse(null, "9999-12-31") }.message)
        DateRange.parse("9999-12-31", null)
    }
}
