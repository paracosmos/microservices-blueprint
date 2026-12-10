package com.matoo.board.application.service.comment

import com.matoo.board.application.port.`in`.CommentUseCase
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.PostQueryPort
import com.matoo.board.domain.model.Comment
import com.matoo.core.event.EventPublisher
import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.UserEventTopic
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service

@Service
class CommentService(
    private val commentCommandPort: CommentCommandPort,
    @Qualifier("postRepositoryAdapter")
    private val repositoryPort: PostQueryPort,
    @Qualifier("redisEventPublisher")
    private val eventPublisher: EventPublisher,
    private val txExecutor: TxExecutor,
) : CommentUseCase {
    companion object {
        private val logger = LoggerFactory.getLogger(CommentService::class.java)
    }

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
                content = content,
            )
        // Make the post existence check + comment save atomic in one transaction.
        // To fill the notification receiver (post author) and title in the event, carry the already loaded post out of the tx.
        val (post, saved) =
            txExecutor.tx {
                val foundPost = repositoryPort.findById(postId).orNotFound()
                val savedComment = commentCommandPort.save(comment)
                foundPost to savedComment
            }
        // Publish the event only after the save succeeds, to avoid phantom notifications and count mismatches (after commit, outside the
        // tx).
        val published =
            eventPublisher.publish(
                topic = UserEventTopic.COMMENT_CREATED,
                data =
                    CommentCreatedEvent(
                        commentId = saved.commentId,
                        postId = saved.postId,
                        userId = saved.userId, // comment author (commenter)
                        postAuthorId = post.userId, // notification receiver (post author)
                        postTitle = post.title,
                        content = saved.content,
                    ),
            )
        // The comment is already committed, so a failed publish loses the notification and count.
        // Outbox and retries are out of scope, so at least log at error so operations can notice and recover.
        if (!published) {
            logger.error(
                "Failed to publish COMMENT_CREATED event after comment commit. commentId={}, postId={}, topic={}",
                saved.commentId,
                saved.postId,
                UserEventTopic.COMMENT_CREATED.value,
            )
        }
        return saved
    }
}
