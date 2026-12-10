package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface UserJpaRepository : JpaRepository<UserEntity, IdType> {
    @EntityGraph(attributePaths = ["providers"])
    fun findByEmail(email: String): UserEntity?

    @EntityGraph(attributePaths = ["providers"])
    fun findByUserId(userId: String): UserEntity?

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        """
        update UserEntity u
           set u.deletedAt = :now, u.role = null
         where u.userId = :id
           and u.deletedAt is null
        """,
    )
    fun softDeleteById(
        @Param("id") id: IdType,
        @Param("now") now: Instant = Instant.now(),
    ): Int

    @Query(
        value = """
           select exists(
            select 1
            from users
            where email = :email
        )
    """,
        nativeQuery = true,
    )
    fun existsByEmail(
        @Param("email") email: String,
    ): Boolean

    // role is read-only on the entity, so it is written with a native update.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update users set role = 'admin' where user_id = :userId and deleted_at is null", nativeQuery = true)
    fun grantAdmin(
        @Param("userId") userId: IdType,
    ): Int

    /** Replaces the hash only while it is still [oldHash]; returns the rows updated. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set password = :newHash, password_changed_at = :at, updated_at = :at " +
                "where user_id = :userId and password = :oldHash and deleted_at is null",
        nativeQuery = true,
    )
    fun updatePassword(
        @Param("userId") userId: String,
        @Param("oldHash") oldHash: String,
        @Param("newHash") newHash: String,
        @Param("at") at: Instant,
    ): Int

    /** Like [updatePassword] for a stronger hash of the same password: password_changed_at stays. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value = "update users set password = :newHash where user_id = :userId and password = :oldHash and deleted_at is null",
        nativeQuery = true,
    )
    fun rehashPassword(
        @Param("userId") userId: String,
        @Param("oldHash") oldHash: String,
        @Param("newHash") newHash: String,
    ): Int

    fun existsByRole(role: String): Boolean

    // Counts withdrawn rows too, which @SQLRestriction would hide.
    @Query(value = "select count(*) from users", nativeQuery = true)
    fun countIncludingDeleted(): Long

    // Restoring is limited to the caller's own (userId) account. It must bypass the @SQLRestriction on deleted_at
    // to revive a soft-deleted row, so it uses a native query.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value = """
        update users
           set deleted_at = null
         where user_id = :userId
           and deleted_at is not null
        """,
        nativeQuery = true,
    )
    fun restoreByUserId(
        @Param("userId") userId: IdType,
    ): Int

    // Finds withdrawn (soft-deleted) accounts only. It must bypass the @SQLRestriction on deleted_at,
    // so it uses a native query. email is unique, so there is at most one row.
    @Query(
        value = """
        select user_id
          from users
         where email = :email
           and deleted_at is not null
         limit 1
        """,
        nativeQuery = true,
    )
    fun findDeletedUserIdByEmail(
        @Param("email") email: String,
    ): String?
}
