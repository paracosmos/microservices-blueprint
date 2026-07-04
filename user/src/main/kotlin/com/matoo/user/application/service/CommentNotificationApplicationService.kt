package com.matoo.user.application.service

import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.CommentNotificationCommand
import com.matoo.user.application.port.`in`.CommentNotificationUseCase
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.PushUseCase
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 댓글 생성 이벤트 소비 오케스트레이션.
 *
 * 트랜잭션 경계는 application service 가 소유한다(AGENTS.md). 수신자/작성자 해석은 readTx 안에서,
 * 이메일/웹푸시 등 외부 I/O 는 tx 밖에서 수행한다.
 *
 * ack 정책: 리스너에 재클레임 기구가 없어 false 는 PEL 누수이므로, 처리 불가/발송 실패도
 * 로그 후 true(ack)로 정리한다(무한 보존 금지). 아웃박스/재시도는 범위 밖.
 */
@Service
class CommentNotificationApplicationService(
    private val userQueryPort: UserQueryPort,
    private val emailUseCase: EmailUseCase,
    private val pushUseCase: PushUseCase,
    private val txExecutor: TxExecutor,
    private val notificationProperties: NotificationProperties,
) : CommentNotificationUseCase {
    companion object {
        private val logger = LoggerFactory.getLogger(CommentNotificationApplicationService::class.java)
        private const val UNKNOWN_COMMENTER = "누군가"
        private const val UNKNOWN_RECEIVER = "회원"
    }

    // 가드 조기 반환(스키마/자기댓글/수신자 결측)과 발송 실패 격리용 광역 catch 는 이 유스케이스의
    // ack 정책(모든 경로 true) 자체이므로 의도된 스타일이다.
    @Suppress("TooGenericExceptionCaught", "ReturnCount", "LongMethod")
    override suspend fun notify(command: CommentNotificationCommand): Boolean {
        val postAuthorId = command.postAuthorId
        // 구 스키마 이벤트(필드 결측): 수신자를 영구히 특정할 수 없다(board 재조회 수단 없음).
        // 어떤 재시도로도 처리 불가 → WARN 후 ack.
        if (postAuthorId == null) {
            logger.warn(
                "Skipping comment notification: legacy event without postAuthorId. commentId={}, postId={}",
                command.commentId,
                command.postId,
            )
            return true
        }

        // 자기 자신의 글에 자기가 단 댓글은 알림 대상이 아니다(정상 no-op).
        if (postAuthorId == command.commenterId) {
            return true
        }

        // 수신자(게시글 작성자) 해석.
        val recipient = txExecutor.readTx { userQueryPort.findById(postAuthorId) }
        if (recipient == null) {
            // 탈퇴 등으로 수신자가 없으면 재시도해도 무의미 → WARN 후 ack.
            logger.warn(
                "Skipping comment notification: recipient(post author) not found. postAuthorId={}, commentId={}",
                postAuthorId,
                command.commentId,
            )
            return true
        }

        // 댓글 작성자 이름 해석(없으면 fallback).
        val commenter = txExecutor.readTx { userQueryPort.findById(command.commenterId) }
        val commenterName = commenter?.name() ?: UNKNOWN_COMMENTER
        val receiverName = recipient.name() ?: UNKNOWN_RECEIVER

        val postTitle = command.postTitle ?: ""
        val commentContent = command.content ?: ""
        val postUrl = "${notificationProperties.postUrlBase}/posts/${command.postId}"

        // 외부 I/O 는 tx 밖. 이메일 발송 실패는 error 로그 후 ack(재클레임 없어 false 는 PEL 누수).
        try {
            emailUseCase.sendCommentNotificationMail(
                to = recipient.email,
                receiverName = receiverName,
                postTitle = postTitle,
                commenterName = commenterName,
                commentContent = commentContent,
                postUrl = postUrl,
            )
        } catch (e: Exception) {
            logger.error(
                "Failed to send comment notification mail. postAuthorId={}, commentId={}",
                postAuthorId,
                command.commentId,
                e,
            )
            // 아웃박스/재시도 범위 밖 → 무한 보존 금지 위해 ack.
            return true
        }

        // 웹푸시는 best-effort. 실패해도 이메일 성공을 무효화하지 않도록 격리한다.
        try {
            pushUseCase.sendToUser(
                userId = postAuthorId,
                title = "댓글이 달렸어요",
                body = "$commenterName 님이 댓글을 남겼습니다.",
            )
        } catch (e: Exception) {
            logger.warn(
                "Failed to send comment notification web push (email already sent). postAuthorId={}, commentId={}",
                postAuthorId,
                command.commentId,
                e,
            )
        }

        return true
    }
}
