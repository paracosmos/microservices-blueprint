package com.matoo.board.application.service.comment

import com.matoo.board.application.port.`in`.CommentUseCase
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.CommentLoadPort
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.PostLoadPort
import com.matoo.board.application.port.out.requireActive
import com.matoo.board.contracts.BoardEventTopic
import com.matoo.board.contracts.BoardEvents
import com.matoo.board.contracts.CommentCreatedEvent
import com.matoo.board.domain.model.Comment
import com.matoo.core.event.EventSerde
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.core.event.outbox.OutboxEvent
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * Command side for comments: a new comment and its event are committed together (Transactional Outbox; the event types
 * carry native reflection hints).
 */
@RegisterReflectionForBinding(EventEnvelope::class, CommentCreatedEvent::class)
@Service
class CommentService(
    private val commentCommandPort: CommentCommandPort,
    private val commentLoadPort: CommentLoadPort,
    @Qualifier("postRepositoryAdapter")
    private val repositoryPort: PostLoadPort,
    private val outboxPort: OutboxPort,
    private val memberPort: MemberPort,
    private val txExecutor: TxExecutor,
) : CommentUseCase {
    override suspend fun addComment(
        postId: String,
        userId: String,
        content: String,
    ): String {
        val comment =
            Comment.create(
                commentId = CoreUtil.generateId(),
                postId = postId,
                userId = userId,
                content = content,
                createdAt = Instant.now(),
            )
        memberPort.requireActive(userId)
        return txExecutor.tx {
            // Locked, so no comment lands on a post that is being removed or hidden.
            val post = repositoryPort.lockShared(postId).orNotFound()
            val saved = commentCommandPort.save(comment)
            val envelope =
                EventSerde.toEnvelope(
                    BoardEventTopic.COMMENT_CREATED,
                    BoardEvents.SOURCE,
                    CommentCreatedEvent(
                        postId = saved.postId,
                        commentId = saved.commentId,
                        postAuthorId = post.userId,
                        commenterId = saved.userId,
                    ),
                )
            outboxPort.append(
                OutboxEvent(
                    id = envelope.eventId,
                    eventType = envelope.eventType,
                    body = EventSerde.serialize(envelope),
                ),
            )
            saved.commentId
        }
    }

    override suspend fun deleteComment(
        postId: String,
        commentId: String,
        userId: String,
    ) {
        memberPort.requireActive(userId)
        txExecutor.tx {
            repositoryPort.findById(postId).orNotFound()
            val comment = commentLoadPort.findById(commentId)?.takeIf { it.postId == postId }.orNotFound()
            comment.assertOwnedBy(userId)
            if (!commentCommandPort.deleteById(commentId)) throw DomainException(ErrorCode.NOT_FOUND)
        }
    }
}
