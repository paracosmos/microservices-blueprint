package com.matoo.core.support.query

import com.querydsl.core.types.dsl.BooleanExpression
import com.querydsl.core.types.dsl.ComparableExpression
import java.time.Instant
import java.time.ZoneId

object DateRangePredicates {
    fun within(
        at: ComparableExpression<Instant>,
        range: DateRange?,
        zone: ZoneId = DateRange.DEFAULT_ZONE,
    ): BooleanExpression? {
        val lower = range?.fromStartOfDay(zone)?.let { at.goe(it) }
        val upper = range?.toStartOfNextDay(zone)?.let { at.lt(it) }
        return if (lower != null && upper != null) lower.and(upper) else lower ?: upper
    }
}
