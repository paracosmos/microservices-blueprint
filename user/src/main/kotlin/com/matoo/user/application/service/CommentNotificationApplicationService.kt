package com.matoo.user.application.service

import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.CommentNotificationCommand
import com.matoo.user.application.model.PushNotice
import com.matoo.user.application.port.`in`.CommentNotificationUseCase
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.PushUseCase
import com.matoo.user.application.port.out.NotificationDedupPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.net.URLEncoder

/**
 * Comment-created event consumer orchestration.
 *
 * The application service owns the transaction boundary (AGENTS.md). Receiver and author resolution happen in readTx,
 * and external I/O such as email and web push happens outside the tx.
 *
 * Ack policy: unprocessable events and send failures are logged and acked (true) as well. The board outbox delivers
 * at least once, so each comment is claimed through [NotificationDedupPort] before sending, and a redelivery would not send again.
 */
@Service
class CommentNotificationApplicationService(
    private val userQueryPort: UserQueryPort,
    private val emailUseCase: EmailUseCase,
    private val pushUseCase: PushUseCase,
    private val txExecutor: TxExecutor,
    private val notificationProperties: NotificationProperties,
    private val dedupPort: NotificationDedupPort,
) : CommentNotificationUseCase {
    companion object {
        private val logger = LoggerFactory.getLogger(CommentNotificationApplicationService::class.java)

        private fun unknownCommenter(locale: SupportedLocale): String =
            when (locale) {
                SupportedLocale.KO -> "누군가"
                SupportedLocale.EN -> "Someone"
            }

        private fun unknownReceiver(locale: SupportedLocale): String =
            when (locale) {
                SupportedLocale.KO -> "회원"
                SupportedLocale.EN -> "there"
            }

        private fun pushNotice(
            locale: SupportedLocale,
            commenter: String?,
        ): PushNotice {
            val name = commenter ?: unknownCommenter(locale)
            return when (locale) {
                SupportedLocale.KO -> PushNotice("댓글이 달렸어요", "$name 님이 댓글을 남겼습니다.")
                SupportedLocale.EN -> PushNotice("New comment", "$name left a comment.")
            }
        }
    }

    // A broken dedup store must not leave the event unacked: send anyway (a duplicate beats a lost notice).
    @Suppress("TooGenericExceptionCaught")
    private suspend fun claimOnce(commentId: String): Boolean =
        try {
            dedupPort.claim("comment:$commentId")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Notification dedup unavailable, sending without it. commentId={}", commentId, e)
            true
        }

    // The guard early returns (own comment / missing receiver) and the broad catch that isolates send failures
    // are this use case's ack policy itself (true on every path), so the style is intended.
    @Suppress("TooGenericExceptionCaught", "ReturnCount", "LongMethod")
    override suspend fun notify(command: CommentNotificationCommand): Boolean {
        val postAuthorId = command.postAuthorId
        // A comment on your own post is not a notification target (normal no-op).
        if (postAuthorId == command.commenterId) {
            return true
        }

        // Resolve the receiver (post author).
        val recipient = txExecutor.readTx { userQueryPort.findById(postAuthorId) }
        if (recipient == null || recipient.suspended) {
            // If the receiver is gone (withdrawn, suspended and so on), retrying is pointless -> WARN, then ack.
            logger.warn(
                "Skipping comment notification: recipient(post author) not found or suspended. postAuthorId={}, commentId={}",
                postAuthorId,
                command.commentId,
            )
            return true
        }

        // Resolve the commenter's name (fallback if missing).
        val commenter = txExecutor.readTx { userQueryPort.findById(command.commenterId) }
        val commenterName = commenter?.name() ?: unknownCommenter(recipient.locale)
        val receiverName = recipient.name() ?: unknownReceiver(recipient.locale)

        if (!claimOnce(command.commentId)) {
            return true
        }
        val postId = URLEncoder.encode(command.postId, Charsets.UTF_8).replace("+", "%20")
        val postUrl = "${notificationProperties.postUrlBase.trimEnd('/')}/posts/$postId"

        // External I/O is outside the tx. An email failure is logged at error and acked.
        try {
            emailUseCase.sendCommentNotificationMail(
                to = recipient.email,
                locale = recipient.locale,
                receiverName = receiverName,
                commenterName = commenterName,
                postUrl = postUrl,
            )
        } catch (e: Exception) {
            logger.error(
                "Failed to send comment notification mail. postAuthorId={}, commentId={}",
                postAuthorId,
                command.commentId,
                e,
            )
            // Already claimed, so a redelivery would not send again.
            return true
        }

        // Web push is best-effort. Isolate it so a failure does not undo the email's success.
        try {
            pushUseCase.sendToUser(userId = postAuthorId, url = "/posts/$postId") { pushNotice(it, commenter?.name()) }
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
