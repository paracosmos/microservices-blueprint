package com.matoo.core.support.query

import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Inclusive date filter translated to the half-open instant range [from 00:00, to+1d 00:00).
data class DateRange(
    val from: LocalDate?,
    val to: LocalDate?,
    val label: String = "기간",
) {
    init {
        requireStatus(from == null || to == null || !from.isAfter(to), ErrorCode.BAD_REQUEST) {
            "$label 시작은 종료보다 이후일 수 없습니다."
        }
    }

    fun fromStartOfDay(zone: ZoneId = DEFAULT_ZONE): Instant? = from?.atStartOfDay(zone)?.toInstant()

    fun toStartOfNextDay(zone: ZoneId = DEFAULT_ZONE): Instant? = to?.plusDays(1)?.atStartOfDay(zone)?.toInstant()

    companion object {
        val DEFAULT_ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
