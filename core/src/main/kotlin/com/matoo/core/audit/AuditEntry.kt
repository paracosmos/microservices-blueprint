package com.matoo.core.audit

import com.matoo.core.support.query.DateRange
import com.matoo.core.util.CoreUtil
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * One change an administrator made. [detail] must hold no personal data: the entry stays after the
 * member is deleted.
 */
data class AuditEntry(
    val actorId: String,
    /** `<target type>.<verb>`, for example `member.suspend`. */
    val action: String,
    val targetId: String,
    val detail: Map<String, Any?>,
    val id: String = CoreUtil.generateId(),
    val createdAt: Instant = Instant.now().truncatedTo(ChronoUnit.SECONDS),
) {
    val targetType: String get() = action.substringBefore('.')
}

/** Which entries to list, newest first; null matches all. */
data class AuditFilter(
    val actorId: String? = null,
    val targetId: String? = null,
    val action: String? = null,
    val period: DateRange = DateRange.ALL,
) {
    companion object {
        /** From query parameters: an empty one counts as absent. */
        fun of(
            actorId: String?,
            targetId: String?,
            action: String?,
            period: DateRange,
        ) = AuditFilter(
            actorId?.ifEmpty { null },
            targetId?.ifEmpty { null },
            action?.ifEmpty { null },
            period,
        )
    }
}
