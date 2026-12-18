package com.matoo.board.adapter.out.persistence.post

import com.matoo.core.constant.IdType
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface PostJpaRepository : JpaRepository<PostEntity, IdType> {
    fun findByPostIdAndHiddenAtIsNull(id: IdType): PostEntity?

    fun existsByPostIdAndHiddenAtIsNull(id: IdType): Boolean

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PostEntity p where p.postId = :id and p.hiddenAt is null")
    fun lockVisible(
        @Param("id") id: IdType,
    ): PostEntity?

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select p from PostEntity p where p.postId = :id and p.hiddenAt is null")
    fun shareVisible(
        @Param("id") id: IdType,
    ): PostEntity?

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        """
        update PostEntity p
           set p.deletedAt = :now               
         where p.postId = :id
           and p.deletedAt is null
        """,
    )
    fun softDeleteById(
        @Param("id") id: IdType,
        @Param("now") now: Instant = Instant.now(),
    ): Int
}
