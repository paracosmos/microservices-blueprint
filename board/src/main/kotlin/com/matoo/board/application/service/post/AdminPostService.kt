package com.matoo.board.application.service.post

import com.matoo.board.application.model.AdminPost
import com.matoo.board.application.model.AdminPostSummary
import com.matoo.board.application.model.PostFilter
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.port.`in`.AdminPostUseCase
import com.matoo.board.application.port.out.AdminPostPort
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.requireActive
import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditPort
import com.matoo.core.audit.Reason
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import java.time.Instant

@Service
@Suppress("LongParameterList") // Everything one moderation change writes.
class AdminPostService(
    private val adminPostPort: AdminPostPort,
    @Qualifier("postRepositoryAdapter")
    private val postCommandPort: PostCommandPort,
    private val commentCommandPort: CommentCommandPort,
    private val memberPort: MemberPort,
    private val outboxPort: OutboxPort,
    private val auditPort: AuditPort,
    private val txExecutor: TxExecutor,
) : AdminPostUseCase {
    override suspend fun search(
        adminId: String,
        filter: PostFilter,
        page: PageQuery,
        sort: Sort<PostSort>,
    ): Page<AdminPostSummary> {
        memberPort.requireActive(adminId)
        return txExecutor.readTx { adminPostPort.search(filter, page, sort) }
    }

    override suspend fun get(
        adminId: String,
        postId: String,
    ): AdminPost {
        memberPort.requireActive(adminId)
        return txExecutor.readTx { adminPostPort.find(postId) }.orNotFound()
    }

    override suspend fun hide(
        adminId: String,
        postId: String,
        reason: Reason,
    ) = setHidden(adminId, postId, hidden = true, reason)

    override suspend fun unhide(
        adminId: String,
        postId: String,
        reason: Reason,
    ) = setHidden(adminId, postId, hidden = false, reason)

    private suspend fun setHidden(
        adminId: String,
        postId: String,
        hidden: Boolean,
        reason: Reason,
    ) {
        memberPort.requireActive(adminId)
        txExecutor.tx {
            val post = adminPostPort.lock(postId).orNotFound()
            if (post.hidden != hidden) {
                adminPostPort.setHidden(postId, if (hidden) Instant.now() else null)
                outboxPort.postChanged(postId)
                val action = if (hidden) "post.hide" else "post.unhide"
                auditPort.append(AuditEntry(adminId, action, postId, mapOf("reason" to reason.value)))
            }
        }
    }

    override suspend fun remove(
        adminId: String,
        postId: String,
    ) {
        memberPort.requireActive(adminId)
        txExecutor.tx {
            val post = adminPostPort.lock(postId).orNotFound()
            postCommandPort.deleteById(postId)
            commentCommandPort.deleteByPostId(postId)
            outboxPort.postChanged(postId)
            auditPort.append(AuditEntry(adminId, "post.delete", postId, mapOf("authorId" to post.authorId)))
        }
    }
}
