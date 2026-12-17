package com.matoo.core.support.query

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/** Whole days in UTC as the half-open range [first day 00:00, day after the last 00:00); a null side is open. */
class DateRange private constructor(
    val startInclusive: Instant?,
    val endExclusive: Instant?,
) {
    companion object {
        /** No bounds: every row. */
        val ALL = DateRange(null, null)

        private val DAY = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
        private val LAST_DAY = LocalDate.of(9999, 12, 30)

        /** [from] and [to] are dates, `YYYY-MM-DD`, both included; an empty one counts as absent. Anything else is 400. */
        fun parse(
            from: String?,
            to: String?,
        ): DateRange {
            val first = day(from)
            val last = day(to)
            // The end is the day after, which must still have a four-digit year.
            if (last != null && last > LAST_DAY) badDate()
            requireStatus(first == null || last == null || first <= last, ErrorCode.BAD_REQUEST) { "from must not be after to" }
            return DateRange(first?.let(::midnight), last?.plusDays(1)?.let(::midnight))
        }

        private fun day(raw: String?): LocalDate? {
            if (raw.isNullOrEmpty()) return null
            if (!DAY.matches(raw)) badDate()
            return try {
                LocalDate.parse(raw)
            } catch (e: DateTimeParseException) {
                badDate(e)
            }
        }

        private fun midnight(day: LocalDate): Instant = day.atStartOfDay(ZoneOffset.UTC).toInstant()

        private fun badDate(cause: Throwable? = null): Nothing = throw DomainException(ErrorCode.BAD_REQUEST, "dates use YYYY-MM-DD", cause)
    }
}
