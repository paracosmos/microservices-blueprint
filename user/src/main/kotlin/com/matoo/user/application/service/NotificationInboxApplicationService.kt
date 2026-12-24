package com.matoo.user.application.service

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.port.`in`.NotificationInboxUseCase
import com.matoo.user.application.port.out.NotificationPort
import com.matoo.user.domain.model.notification.Notification
import org.springframework.stereotype.Service
import java.time.Instant

@Service
class NotificationInboxApplicationService(
    private val notificationPort: NotificationPort,
    private val txExecutor: TxExecutor,
) : NotificationInboxUseCase {
    companion object {
        /** The most notifications listed, and marked as read, at once. */
        const val LIMIT = 50
    }

    override suspend fun latest(userId: String): List<Notification> = txExecutor.readTx { notificationPort.latest(userId, LIMIT) }

    override suspend fun markRead(
        userId: String,
        ids: List<String>,
    ) {
        if (ids.size !in 1..LIMIT) throw DomainException(ErrorCode.BAD_REQUEST, "ids must have 1 to $LIMIT items")
        txExecutor.tx { notificationPort.markRead(userId, ids, Instant.now()) }
    }
}
