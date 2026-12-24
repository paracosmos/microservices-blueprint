package com.matoo.user.adapter.out.persistence.notification

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface NotificationJpaRepository : JpaRepository<NotificationEntity, String> {
    fun findByUserIdOrderByCreatedAtDescIdDesc(
        userId: String,
        pageable: Pageable,
    ): List<NotificationEntity>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "insert into notifications (id, user_id, kind, payload, created_at) " +
                "values (:id, :userId, :kind, :payload, :createdAt) on conflict do nothing",
        nativeQuery = true,
    )
    fun insertIfAbsent(
        @Param("id") id: String,
        @Param("userId") userId: String,
        @Param("kind") kind: String,
        @Param("payload") payload: String,
        @Param("createdAt") createdAt: Instant,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update NotificationEntity n set n.readAt = :at where n.userId = :userId and n.id in :ids and n.readAt is null")
    fun markRead(
        @Param("userId") userId: String,
        @Param("ids") ids: Collection<String>,
        @Param("at") at: Instant,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from NotificationEntity n where n.userId in :userIds")
    fun deleteByUsers(
        @Param("userIds") userIds: Collection<String>,
    ): Int
}
