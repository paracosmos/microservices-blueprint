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
        // post 존재 확인 + comment 저장을 단일 트랜잭션으로 원자화한다.
        // 알림 수신자(게시글 작성자)·제목을 이벤트에 채우려면 이미 조회하는 post 값을 tx 밖으로 반출한다.
        val (post, saved) =
            txExecutor.tx {
                val foundPost = repositoryPort.findById(postId).orNotFound()
                val savedComment = commentCommandPort.save(comment)
                foundPost to savedComment
            }
        // 저장이 성공한 뒤에 이벤트를 발행해야 유령 알림/카운트 불일치를 막을 수 있다(커밋 후 tx 밖).
        val published =
            eventPublisher.publish(
                topic = UserEventTopic.COMMENT_CREATED,
                data =
                    CommentCreatedEvent(
                        commentId = saved.commentId,
                        postId = saved.postId,
                        userId = saved.userId, // 댓글 작성자(commenter)
                        postAuthorId = post.userId, // 알림 수신자(게시글 작성자)
                        postTitle = post.title,
                        content = saved.content,
                    ),
            )
        // 댓글은 이미 커밋됐으나 이벤트 발행이 실패하면 알림/카운트가 유실된다.
        // 아웃박스/재시도는 범위 밖이므로, 최소한 운영이 감지·복구할 수 있도록 error 로 남긴다.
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
