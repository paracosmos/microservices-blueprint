package com.matoo.core.audit

import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(description = "Why the change is made")
data class ReasonRequest(
    @field:Schema(description = "1 to 500 characters, kept in the audit log for good: no names or contact details")
    val reason: String,
)

@Schema(description = "One change an administrator made")
data class AuditEntryResponse(
    val id: String,
    val actorId: String,
    val action: String,
    val targetType: String,
    val targetId: String,
    @field:Schema(description = "What else is known about the change, such as the reason")
    val detail: Map<String, Any?>,
    val createdAt: Instant,
) {
    companion object {
        fun from(e: AuditEntry) = AuditEntryResponse(e.id, e.actorId, e.action, e.targetType, e.targetId, e.detail, e.createdAt)
    }
}
