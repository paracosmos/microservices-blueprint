package com.matoo.board.adapter.out.persistence.file

import com.matoo.board.domain.model.FileStatus
import com.matoo.core.constant.IdType
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface FileJpaRepository : JpaRepository<FileEntity, IdType> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        """
        update FileEntity f
           set f.deletedAt = :now               
         where f.fileId = :id
           and f.deletedAt is null
        """,
    )
    fun softDeleteById(
        @Param("id") id: IdType,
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

    fun findByStatusAndCreatedAtBeforeOrderByCreatedAt(
        status: FileStatus,
        before: Instant,
        limit: Limit,
    ): List<FileEntity>
}
