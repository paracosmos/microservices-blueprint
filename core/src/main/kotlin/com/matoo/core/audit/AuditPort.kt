package com.matoo.core.audit

import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery

/** The append-only `admin_audit_log` table of the service's own database. Blocking; call inside a transaction block. */
interface AuditPort {
    /** Records [entry] in the transaction of the change, so neither is kept without the other. */
    fun append(entry: AuditEntry)

    fun find(
        filter: AuditFilter,
        page: PageQuery,
    ): Page<AuditEntry>
}
