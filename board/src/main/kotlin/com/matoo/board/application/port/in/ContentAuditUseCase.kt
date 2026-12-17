package com.matoo.board.application.port.`in`

import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditFilter
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery

/** What administrators changed about board's content. Callers must have checked the admin role. */
fun interface ContentAuditUseCase {
    suspend fun list(
        adminId: String,
        filter: AuditFilter,
        page: PageQuery,
    ): Page<AuditEntry>
}
