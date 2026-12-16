package com.matoo.board.application.service.post

import com.matoo.board.application.port.`in`.PostUseCase
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostLoadPort
import com.matoo.board.application.port.out.requireActive
import com.matoo.board.contracts.PostChangedEvent
import com.matoo.board.domain.model.Post
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import java.time.Instant

/** Command side for posts: every change records `board.post.changed` in the same transaction (Transactional Outbox). */
@RegisterReflectionForBinding(EventEnvelope::class, PostChangedEvent::class)
@Service
class PostService(
    @Qualifier("postRepositoryAdapter")
    private val postCommandPort: PostCommandPort,
    @Qualifier("postRepositoryAdapter")
    private val postLoadPort: PostLoadPort,
    private val commentCommandPort: CommentCommandPort,
    private val memberPort: MemberPort,
    private val outboxPort: OutboxPort,
    private val txExecutor: TxExecutor,
) : PostUseCase {
    override suspend fun create(
        userId: String,
        title: String,
        content: String,
    ): String {
        val post =
            Post.create(
                postId = CoreUtil.generateId(),
                userId = userId,
                title = title,
                content = content,
                createdAt = Instant.now(),
            )
        memberPort.requireActive(userId)
        return txExecutor.tx {
            postCommandPort.save(post).postId.also { outboxPort.postChanged(it) }
        }
    }

    override suspend fun update(
        postId: String,
        userId: String,
        title: String,
        content: String,
    ) {
        memberPort.requireActive(userId)
        txExecutor.tx {
            val post = postLoadPort.findById(postId).orNotFound()
            postCommandPort.save(post.editBy(userId, title, content))
            outboxPort.postChanged(postId)
        }
    }

    override suspend fun delete(
        postId: String,
        userId: String,
    ) {
        memberPort.requireActive(userId)
        txExecutor.tx {
            // Make the post soft-delete and the cascading cleanup of the same postId's comments atomic in one transaction (no partial
            // commit).
            val post = postLoadPort.findById(postId).orNotFound()
            post.assertOwnedBy(userId)
            if (postCommandPort.deleteById(postId)) outboxPort.postChanged(postId)
            commentCommandPort.deleteByPostId(postId)
        }
    }
}
