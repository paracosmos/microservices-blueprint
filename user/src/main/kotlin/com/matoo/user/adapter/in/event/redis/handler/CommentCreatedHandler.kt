package com.matoo.user.adapter.`in`.event.redis.handler

import com.matoo.core.event.EventHandler
import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.EventEnvelope
import com.matoo.user.application.model.CommentNotificationCommand
import com.matoo.user.application.port.`in`.CommentNotificationUseCase
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.stereotype.Component

/**
 * 얇은 어댑터: 이벤트를 커맨드로 매핑해 유스케이스에 위임하고, 결과를 ack boolean 으로 반환한다.
 * 수신자 해석/트랜잭션/발송은 application service 가 소유한다(어댑터에서 tx 를 열지 않는다).
 */
@RegisterReflectionForBinding(EventEnvelope::class, CommentCreatedEvent::class)
@Component
class CommentCreatedHandler(
    private val commentNotificationUseCase: CommentNotificationUseCase,
) : EventHandler<CommentCreatedEvent> {
    override suspend fun handle(event: CommentCreatedEvent): Boolean =
        commentNotificationUseCase.notify(
            CommentNotificationCommand(
                commentId = event.commentId,
                postId = event.postId,
                commenterId = event.userId,
                postAuthorId = event.postAuthorId,
                postTitle = event.postTitle,
                content = event.content,
            ),
        )
}
