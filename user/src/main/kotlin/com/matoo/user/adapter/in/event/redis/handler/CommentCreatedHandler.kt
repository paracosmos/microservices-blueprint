package com.matoo.user.adapter.`in`.event.redis.handler

import com.matoo.core.event.EventHandler
import com.matoo.core.event.dto.CommentCreatedEvent
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class CommentCreatedHandler() : EventHandler<CommentCreatedEvent> {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun handle(event: CommentCreatedEvent): Boolean {
        // 알림 수신자는 "게시글 작성자" 여야 한다. 그러나 현재 페이로드/조회 수단으로는 특정할 수 없다.
        //  - CommentCreatedEvent(commentId, postId, userId) 의 userId 는 board 발행측에서 "댓글 작성자"다(게시글 작성자가 아님).
        //  - board 공개 상세(/api/v1/board/public/{postId})는 작성자 내부 식별자(userId)를 의도적으로 노출하지 않는다.
        //  - 게시글 작성자를 돌려주는 board 내부 조회 엔드포인트가 없다.
        //  - user 서비스는 게시글 소유 정보를 갖지 않는다(게시글은 board 도메인).
        // 이벤트 스키마(core/event/dto) 필드 변경은 금지 제약이므로, 지금은 실제 발송이 불가능하다.
        // ack + XDEL 로 이벤트를 소실시키지 않도록 false 를 반환해 pending 에 보존하고,
        // 운영이 감지·복구할 수 있도록 error 로 남긴다.
        // 후속 작업(별도): CommentCreatedEvent 에 게시글 작성자 id 를 보강하거나,
        //                board 에 게시글 작성자 조회용 internal 엔드포인트를 신설해야 실제 발송이 가능하다.
        logger.error(
            "Cannot deliver comment notification: recipient (post author) is not resolvable from " +
                "CommentCreatedEvent. Requires event schema enrichment (post author id) or a board internal " +
                "lookup endpoint. Event preserved (not acked). commentId={}, postId={}",
            event.commentId, event.postId
        )
        return false
    }
}
