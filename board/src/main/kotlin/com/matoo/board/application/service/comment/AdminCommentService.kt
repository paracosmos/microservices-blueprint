package com.matoo.board.application.service.comment

import com.matoo.board.application.model.AdminComment
import com.matoo.board.application.model.CommentFilter
import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.port.`in`.AdminCommentUseCase
import com.matoo.board.application.port.out.AdminCommentPort
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.CommentLoadPort
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.requireActive
import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.stereotype.Service

@Service
class AdminCommentService(
    private val adminCommentPort: AdminCommentPort,
    private val commentLoadPort: CommentLoadPort,
    private val commentCommandPort: CommentCommandPort,
    private val memberPort: MemberPort,
    private val auditPort: AuditPort,
    private val txExecutor: TxExecutor,
) : AdminCommentUseCase {
    override suspend fun search(
        adminId: String,
        filter: CommentFilter,
        page: PageQuery,
        sort: Sort<CommentSort>,
    ): Page<AdminComment> {
        memberPort.requireActive(adminId)
        return txExecutor.readTx { adminCommentPort.search(filter, page, sort) }
    }

    override suspend fun remove(
        adminId: String,
        commentId: String,
    ) {
        memberPort.requireActive(adminId)
        txExecutor.tx {
            val comment = commentLoadPort.findById(commentId).orNotFound()
            // A concurrent removal may win between the read and the update.
            if (!commentCommandPort.deleteById(commentId)) throw DomainException(ErrorCode.NOT_FOUND)
            auditPort.append(AuditEntry(adminId, "comment.delete", commentId, mapOf("authorId" to comment.userId)))
        }
    }
}
