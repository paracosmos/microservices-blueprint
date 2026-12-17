package com.matoo.board.application.service

import com.matoo.board.application.port.`in`.ContentAuditUseCase
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.requireActive
import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.stereotype.Service

@Service
class ContentAuditService(
    private val auditPort: AuditPort,
    private val memberPort: MemberPort,
    private val txExecutor: TxExecutor,
) : ContentAuditUseCase {
    override suspend fun list(
        adminId: String,
        filter: AuditFilter,
        page: PageQuery,
    ): Page<AuditEntry> {
        memberPort.requireActive(adminId)
        return txExecutor.readTx { auditPort.find(filter, page) }
    }
}
