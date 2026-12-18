package com.matoo.board.adapter.out.persistence.like

import com.matoo.core.constant.IdType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

/** Longest wait for the post row's lock in a like or unlike. */
const val LOCK_TIMEOUT_MS = 500

/** Likes and posts.like_count, in PostgreSQL statements; the count changes only by one, never read and written back. */
interface PostLikeJpaRepository : JpaRepository<PostLikeEntity, PostLikeId> {
    /** Bounds the wait for row locks to the rest of the transaction. */
    @Modifying
    @Query(value = "set local lock_timeout = '${LOCK_TIMEOUT_MS}ms'", nativeQuery = true)
    fun limitLockWait()

    /** Returns 0 when the like is there already. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value = "insert into post_likes (post_id, user_id, created_at) values (:postId, :userId, now()) on conflict do nothing",
        nativeQuery = true,
    )
    fun insertIfAbsent(
        @Param("postId") postId: IdType,
        @Param("userId") userId: IdType,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from post_likes where post_id = :postId and user_id = :userId", nativeQuery = true)
    fun deleteLike(
        @Param("postId") postId: IdType,
        @Param("userId") userId: IdType,
    ): Int

    /** Counts a like of a visible post only; returns 0 for a hidden, deleted or missing one. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update posts set like_count = like_count + 1 " +
                "where id = :postId and deleted_at is null and hidden_at is null",
        nativeQuery = true,
    )
    fun countUp(
        @Param("postId") postId: IdType,
    ): Int

    /** Also on a hidden or deleted post, so the count stays the number of rows. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update posts set like_count = like_count - 1 where id = :postId and like_count > 0", nativeQuery = true)
    fun countDown(
        @Param("postId") postId: IdType,
    ): Int

    @Query("select l.postId from PostLikeEntity l where l.userId = :userId order by l.postId")
    fun findPostIdsByUserId(
        @Param("userId") userId: IdType,
    ): List<IdType>
}
