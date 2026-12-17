package com.matoo.core.support.query

import com.querydsl.core.types.dsl.BooleanExpression
import com.querydsl.core.types.dsl.ComparableExpression
import java.time.Instant

object DateRangePredicates {
    /** Null when [range] has no bounds. */
    fun within(
        at: ComparableExpression<Instant>,
        range: DateRange,
    ): BooleanExpression? {
        val lower = range.startInclusive?.let { at.goe(it) }
        val upper = range.endExclusive?.let { at.lt(it) }
        return if (lower != null && upper != null) lower.and(upper) else lower ?: upper
    }
}
