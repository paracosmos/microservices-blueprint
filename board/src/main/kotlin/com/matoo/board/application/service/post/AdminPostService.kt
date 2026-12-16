package com.matoo.board.application.service.post

import com.matoo.board.application.port.`in`.AdminPostUseCase
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostLoadPort
import com.matoo.board.application.port.out.requireActive
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service

/** Command side for moderation. */
@Service
class AdminPostService(
    @Qualifier("postRepositoryAdapter")
    private val postCommandPort: PostCommandPort,
    @Qualifier("postRepositoryAdapter")
    private val postLoadPort: PostLoadPort,
    private val commentCommandPort: CommentCommandPort,
    private val memberPort: MemberPort,
    private val outboxPort: OutboxPort,
    private val txExecutor: TxExecutor,
) : AdminPostUseCase {
    override suspend fun remove(
        postId: String,
        adminId: String,
    ): String {
        memberPort.requireActive(adminId)
        return txExecutor.tx {
            val post = postLoadPort.findById(postId).orNotFound()
            // A concurrent removal may win between the read and the update.
            if (!postCommandPort.deleteById(postId)) throw DomainException(ErrorCode.NOT_FOUND)
            outboxPort.postChanged(postId)
            commentCommandPort.deleteByPostId(postId)
            post.userId
        }
    }
}
