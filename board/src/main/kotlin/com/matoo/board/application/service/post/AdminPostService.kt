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
import com.matoo.board.application.port.out.PostReportPort
import com.matoo.board.application.port.out.requireActive
import com.matoo.board.domain.model.BoardText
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
    private val postReportPort: PostReportPort,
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

    override suspend fun edit(
        adminId: String,
        postId: String,
        title: String,
        content: String,
    ) {
        val newTitle = BoardText.title(title)
        val newContent = BoardText.content(content)
        memberPort.requireActive(adminId)
        txExecutor.tx {
            val post = adminPostPort.lock(postId).orNotFound()
            val changed =
                listOfNotNull(
                    "title".takeIf { post.title != newTitle },
                    "content".takeIf { post.content != newContent },
                )
            if (changed.isNotEmpty()) {
                adminPostPort.setText(postId, newTitle, newContent)
                outboxPort.postChanged(postId)
                // Not the old text: the log can never be erased.
                auditPort.append(AuditEntry(adminId, "post.edit", postId, mapOf("authorId" to post.authorId, "changed" to changed)))
            }
        }
    }

    override suspend fun hide(
        adminId: String,
        postId: String,
        reason: Reason,
    ) = decide(adminId, postId, Decision.HIDE, reason)

    override suspend fun unhide(
        adminId: String,
        postId: String,
        reason: Reason,
    ) = decide(adminId, postId, Decision.UNHIDE, reason)

    override suspend fun dismissReports(
        adminId: String,
        postId: String,
        reason: Reason,
    ) = decide(adminId, postId, Decision.DISMISS, reason)

    private suspend fun decide(
        adminId: String,
        postId: String,
        decision: Decision,
        reason: Reason,
    ) {
        memberPort.requireActive(adminId)
        txExecutor.tx {
            val post = adminPostPort.lock(postId).orNotFound()
            if (decision == Decision.UNHIDE && !post.hidden) return@tx
            val reports = postReportPort.settle(postId)
            val hide = decision == Decision.HIDE
            // Without open reports an administrator hid the post, or its reporters were purged: dismissing must not show it.
            val moves = post.hidden != hide && (reports > 0 || decision != Decision.DISMISS)
            if (moves) {
                adminPostPort.setHidden(postId, if (hide) Instant.now() else null)
                outboxPort.postChanged(postId)
            }
            if (moves || reports > 0) {
                auditPort.append(AuditEntry(adminId, decision.action, postId, decisionDetail(reason, reports)))
            }
        }
    }

    private fun decisionDetail(
        reason: Reason,
        settled: Int,
    ): Map<String, Any> = mapOf("reason" to reason.value) + if (settled > 0) mapOf("reports" to settled) else emptyMap()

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

    private enum class Decision(
        val action: String,
    ) {
        HIDE("post.hide"),
        UNHIDE("post.unhide"),
        DISMISS("post.dismiss_reports"),
    }
}
