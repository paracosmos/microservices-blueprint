package com.matoo.board.application.service.post

import com.matoo.board.application.port.`in`.PostReportUseCase
import com.matoo.board.application.port.out.AdminPostPort
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.PostReportPort
import com.matoo.board.application.port.out.requireActive
import com.matoo.board.domain.model.ReportReason
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.time.Instant

/** Reports: the report, the hiding and its event are written in one transaction, under the post row's lock. */
@Service
class PostReportService(
    private val postReportPort: PostReportPort,
    private val adminPostPort: AdminPostPort,
    private val memberPort: MemberPort,
    private val outboxPort: OutboxPort,
    private val txExecutor: TxExecutor,
    @Value("\${reports.hide-threshold}")
    private val hideThreshold: Long,
) : PostReportUseCase {
    init {
        require(hideThreshold > 0) { "reports.hide-threshold must be 1 or more: $hideThreshold" }
    }

    override suspend fun report(
        postId: String,
        userId: String,
        reason: String,
    ) {
        val parsed = ReportReason.parse(reason)
        if (postId.length > MAX_POST_ID) throw DomainException(ErrorCode.NOT_FOUND, "Not Found")
        memberPort.requireActive(userId)
        refusingBusy {
            txExecutor.tx {
                val authorId = postReportPort.lockVisible(postId).orNotFound()
                if (authorId == userId) throw DomainException(ErrorCode.FORBIDDEN, "a member cannot report their own post")
                if (postReportPort.add(postId, userId, parsed) && postReportPort.countOpen(postId) >= hideThreshold) {
                    adminPostPort.setHidden(postId, Instant.now())
                    outboxPort.postChanged(postId)
                }
            }
        }
    }
}
