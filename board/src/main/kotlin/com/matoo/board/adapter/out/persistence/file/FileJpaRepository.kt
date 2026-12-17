package com.matoo.board.adapter.out.persistence.file

import com.matoo.core.constant.IdType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface FileJpaRepository : JpaRepository<FileEntity, IdType> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        nativeQuery = true,
        value = """
        update {h-schema}files
           set deleted_at = :now,
               status = case when created_at > :uploadableSince then 'PENDING' else status end
         where id = :id
           and deleted_at is null
        """,
    )
    fun softDeleteById(
        @Param("id") id: IdType,
        @Param("uploadableSince") uploadableSince: Instant,
        @Param("now") now: Instant = Instant.now(),
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        """
        update FileEntity f
           set f.deletedAt = :now
         where f.fileId = :id
           and f.status = com.matoo.board.domain.model.FileStatus.PENDING
           and f.deletedAt is null
        """,
    )
    fun softDeletePendingById(
        @Param("id") id: IdType,
        @Param("now") now: Instant = Instant.now(),
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        """
        update FileEntity f
           set f.status = com.matoo.board.domain.model.FileStatus.ACTIVE,
               f.updatedAt = :now
         where f.fileId = :id
           and f.userId = :userId
           and f.status = com.matoo.board.domain.model.FileStatus.PENDING
           and f.deletedAt is null
        """,
    )
    fun activate(
        @Param("id") id: IdType,
        @Param("userId") userId: String,
        @Param("now") now: Instant = Instant.now(),
    ): Int

    /** Pending files created before [before], soft-deleted ones included, oldest first. */
    @Query(
        nativeQuery = true,
        value = """
        select * from {h-schema}files
         where status = 'PENDING'
           and created_at < :before
         order by created_at, id
         limit :limit
        """,
    )
    fun findStalePendingIncludingDeleted(
        @Param("before") before: Instant,
        @Param("limit") limit: Int,
    ): List<FileEntity>

    @Query(
        nativeQuery = true,
        value = "select count(*) from {h-schema}files where id = :id and status = 'PENDING'",
    )
    fun countPendingIncludingDeleted(
        @Param("id") id: IdType,
    ): Long

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        nativeQuery = true,
        value = "delete from {h-schema}files where id = :id and status = 'PENDING' and deleted_at is not null",
    )
    fun purgeDeletedPending(
        @Param("id") id: IdType,
    ): Int
}
