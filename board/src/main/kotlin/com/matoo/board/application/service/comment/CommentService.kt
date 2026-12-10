package com.matoo.board.application.service.comment

import com.matoo.board.application.model.OutboxEvent
import com.matoo.board.application.port.`in`.CommentUseCase
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.OutboxPort
import com.matoo.board.application.port.out.PostQueryPort
import com.matoo.board.domain.model.BoardText
import com.matoo.board.domain.model.Comment
import com.matoo.core.event.EventSerde
import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.core.event.dto.UserEventTopic
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import java.time.Instant

/** Comments; a new comment and its event are committed together (Transactional Outbox; the event types carry native reflection hints). */
@RegisterReflectionForBinding(EventEnvelope::class, CommentCreatedEvent::class)
@Service
class CommentService(
    private val commentCommandPort: CommentCommandPort,
    @Qualifier("postRepositoryAdapter")
    private val repositoryPort: PostQueryPort,
    private val outboxPort: OutboxPort,
    private val txExecutor: TxExecutor,
) : CommentUseCase {
    override suspend fun addComment(
        postId: String,
        userId: String,
        content: String,
    ): Comment {
        val comment =
            Comment(
                commentId = CoreUtil.generateId(),
                postId = postId,
                userId = userId,
                content = BoardText.comment(content),
                createdAt = Instant.now(),
            )
        return txExecutor.tx {
            val post = repositoryPort.findById(postId).orNotFound()
            val saved = commentCommandPort.save(comment)
            val envelope =
                EventSerde.toEnvelope(
                    UserEventTopic.COMMENT_CREATED,
                    CommentCreatedEvent(
                        commentId = saved.commentId,
                        postId = saved.postId,
                        userId = saved.userId,
                        postAuthorId = post.userId,
                    ),
                )
            outboxPort.append(
                OutboxEvent(
                    id = envelope.eventId,
                    eventType = envelope.type,
                    body = EventSerde.serialize(envelope),
                ),
            )
            saved
        }
    }
}
