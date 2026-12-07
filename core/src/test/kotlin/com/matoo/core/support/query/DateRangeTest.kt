package com.matoo.core.support.query

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DateRangeTest {
    @Test
    fun `from maps to start of day and to maps to start of the next day in KST`() {
        val range = DateRange(LocalDate.of(2026, 9, 17), LocalDate.of(2026, 9, 18))

        assertEquals(Instant.parse("2026-09-16T15:00:00Z"), range.fromStartOfDay())
        assertEquals(Instant.parse("2026-09-18T15:00:00Z"), range.toStartOfNextDay())
    }

    @Test
    fun `open ends produce no bound`() {
        val range = DateRange(null, null)

        assertNull(range.fromStartOfDay())
        assertNull(range.toStartOfNextDay())
    }

    @Test
    fun `same day is a valid one-day range`() {
        val day = LocalDate.of(2026, 9, 17)

        DateRange(day, day)
    }

    @Test
    fun `from after to is rejected as 400 with the labeled message`() {
        val e =
            assertThrows<DomainException> {
                DateRange(LocalDate.of(2026, 9, 18), LocalDate.of(2026, 9, 17), "작성일")
            }

        assertEquals(ErrorCode.BAD_REQUEST, e.errorCode)
        assertEquals("작성일 시작은 종료보다 이후일 수 없습니다.", e.message)
    }
}
