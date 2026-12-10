package com.matoo.board.adapter.out.persistence.outbox

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface OutboxJpaRepository : JpaRepository<OutboxEventEntity, String> {
    @Query("select e from OutboxEventEntity e where e.publishedAt is null order by e.createdAt, e.id")
    fun findPending(pageable: Pageable): List<OutboxEventEntity>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update OutboxEventEntity e set e.publishedAt = :at where e.id in :ids")
    fun markPublished(
        @Param("ids") ids: List<String>,
        @Param("at") at: Instant,
    ): Int

    @Query("select e.id from OutboxEventEntity e where e.publishedAt < :cutoff order by e.publishedAt")
    fun findPublishedBefore(
        @Param("cutoff") cutoff: Instant,
        pageable: Pageable,
    ): List<String>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from OutboxEventEntity e where e.id in :ids")
    fun deleteByIds(
        @Param("ids") ids: List<String>,
    ): Int
}
