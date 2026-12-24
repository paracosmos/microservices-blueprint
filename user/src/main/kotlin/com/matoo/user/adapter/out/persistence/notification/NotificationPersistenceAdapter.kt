package com.matoo.user.adapter.out.persistence.notification

import com.matoo.user.application.port.out.NotificationPort
import com.matoo.user.domain.model.notification.Notification
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Repository
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue
import java.time.Instant

@Repository
class NotificationPersistenceAdapter(
    private val repository: NotificationJpaRepository,
) : NotificationPort {
    private val mapper = jacksonObjectMapper()

    override fun insertIfAbsent(notification: Notification) {
        repository.insertIfAbsent(
            id = notification.id,
            userId = notification.userId,
            kind = notification.kind,
            payload = mapper.writeValueAsString(notification.payload),
            createdAt = notification.createdAt,
        )
    }

    override fun latest(
        userId: String,
        limit: Int,
    ): List<Notification> =
        repository.findByUserIdOrderByCreatedAtDescIdDesc(userId, PageRequest.of(0, limit)).map {
            Notification(it.id, it.userId, it.kind, mapper.readValue(it.payload), it.createdAt, it.readAt)
        }

    override fun markRead(
        userId: String,
        ids: Collection<String>,
        at: Instant,
    ) {
        repository.markRead(userId, ids, at)
    }
}
