package com.matoo.board.adapter.out.persistence.author

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface MemberProfileJpaRepository : JpaRepository<MemberProfileEntity, String> {
    /** Replaces the copy when it has a lower version; returns the rows updated. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update member_profiles set nickname = :nickname, status = :status, version = :version, updated_at = :at " +
                "where user_id = :userId and version < :version",
        nativeQuery = true,
    )
    fun updateIfOlder(
        @Param("userId") userId: String,
        @Param("nickname") nickname: String?,
        @Param("status") status: String,
        @Param("version") version: Long,
        @Param("at") at: Instant,
    ): Int

    /** Adds the first copy of a member; returns 0 when there is one already, also one a racing transaction just added. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "insert into member_profiles (user_id, nickname, status, version, updated_at) " +
                "values (:userId, :nickname, :status, :version, :at) on conflict do nothing",
        nativeQuery = true,
    )
    fun insertIfAbsent(
        @Param("userId") userId: String,
        @Param("nickname") nickname: String?,
        @Param("status") status: String,
        @Param("version") version: Long,
        @Param("at") at: Instant,
    ): Int

    fun findByUserIdInAndStatus(
        userIds: Collection<String>,
        status: String,
    ): List<MemberProfileEntity>
}
