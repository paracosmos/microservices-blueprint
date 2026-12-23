package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import com.matoo.user.domain.model.provider.ProviderKey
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

    @EntityGraph(attributePaths = ["providers"])
    @Query(
        "select u from UserEntity u where exists " +
            "(select 1 from ProviderEntity p where p.user = u and p.providerKey = :key and p.providerUid = :uid)",
    )
    fun findByIdentity(
        @Param("key") key: ProviderKey,
        @Param("uid") uid: String,
    ): UserEntity?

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
    @Query(value = "update users set role = 'admin' where id = :userId and deleted_at is null", nativeQuery = true)
    fun grantAdmin(
        @Param("userId") userId: IdType,
    ): Int

    /** Replaces the hash only while it is still [oldHash]; returns the rows updated. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set password_hash = :newHash, password_changed_at = :at, updated_at = :at " +
                "where id = :userId and password_hash = :oldHash and deleted_at is null",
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
        value = "update users set password_hash = :newHash where id = :userId and password_hash = :oldHash and deleted_at is null",
        nativeQuery = true,
    )
    fun rehashPassword(
        @Param("userId") userId: String,
        @Param("oldHash") oldHash: String,
        @Param("newHash") newHash: String,
    ): Int

    fun existsByRoleAndSuspendedAtIsNull(role: String): Boolean

    // Counts withdrawn rows too, which @SQLRestriction would hide.
    @Query(value = "select count(*) from users", nativeQuery = true)
    fun countIncludingDeleted(): Long

    // Native: the @SQLRestriction on deleted_at would hide the withdrawn row.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value = "update users set deleted_at = null where id = :userId and deleted_at >= :since and suspended_at is null",
        nativeQuery = true,
    )
    fun restoreWithdrawn(
        @Param("userId") userId: IdType,
        @Param("since") since: Instant,
    ): Int

    @Query(
        value = "select id from users where deleted_at < :cutoff order by deleted_at limit :limit",
        nativeQuery = true,
    )
    fun findWithdrawnBefore(
        @Param("cutoff") cutoff: Instant,
        @Param("limit") limit: Int,
    ): List<String>

    // FOR UPDATE reads current rows and makes a racing restore wait for the purge; locking in id order
    // keeps two purges from deadlocking. Rows restored meanwhile drop out.
    @Query(
        value =
            "select id as id, profile_version as version from users " +
                "where id in (:ids) and deleted_at < :cutoff order by id for update",
        nativeQuery = true,
    )
    fun lockWithdrawn(
        @Param("ids") ids: Collection<String>,
        @Param("cutoff") cutoff: Instant,
    ): List<MemberVersion>

    /** Sets the given columns of an active member, null keeps one; returns the rows updated. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set nickname = coalesce(cast(:nickname as varchar), nickname), " +
                "locale = coalesce(cast(:locale as varchar), locale), updated_at = :at " +
                "where id = :userId and deleted_at is null",
        nativeQuery = true,
    )
    fun updateProfile(
        @Param("userId") userId: String,
        @Param("nickname") nickname: String?,
        @Param("locale") locale: String?,
        @Param("at") at: Instant,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from user_identities where user_id in (:ids)", nativeQuery = true)
    fun deleteProviders(
        @Param("ids") ids: Collection<String>,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from push_subscriptions where user_id in (:ids)", nativeQuery = true)
    fun deletePushSubscriptions(
        @Param("ids") ids: Collection<String>,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from terms_consents where user_id in (:ids)", nativeQuery = true)
    fun deleteConsents(
        @Param("ids") ids: Collection<String>,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from users where id in (:ids) and deleted_at < :cutoff", nativeQuery = true)
    fun deleteWithdrawn(
        @Param("ids") ids: Collection<String>,
        @Param("cutoff") cutoff: Instant,
    ): Int

    // Finds withdrawn (soft-deleted) accounts only. It must bypass the @SQLRestriction on deleted_at,
    // so it uses a native query. email is unique, so there is at most one row.
    @Query(
        value = """
        select id as id, locale as locale
          from users
         where email = :email
           and deleted_at >= :since
           and suspended_at is null
         limit 1
        """,
        nativeQuery = true,
    )
    fun findRestorable(
        @Param("email") email: String,
        @Param("since") since: Instant,
    ): RestorableRow?
}

/** A member's snapshot version. */
interface MemberVersion {
    fun getId(): String

    fun getVersion(): Long
}

/** A withdrawn member who can still come back. */
interface RestorableRow {
    fun getId(): String

    fun getLocale(): String
}
