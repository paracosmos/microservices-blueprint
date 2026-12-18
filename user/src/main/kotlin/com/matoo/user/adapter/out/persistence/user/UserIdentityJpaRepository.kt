package com.matoo.user.adapter.out.persistence.user

import com.matoo.user.adapter.out.persistence.provider.ProviderEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

/** Changes of a member's sign-in methods: the row lock that orders them, unlinking, email verification and the password reset. */
interface UserIdentityJpaRepository : JpaRepository<ProviderEntity, String> {
    /** Locks an active member's row until the transaction ends; returns its id, or null. */
    @Query(value = "select id from users where id = :userId and deleted_at is null for update", nativeQuery = true)
    fun lockActive(
        @Param("userId") userId: String,
    ): String?

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from user_identities where user_id = :userId and provider = :provider", nativeQuery = true)
    fun deleteIdentity(
        @Param("userId") userId: String,
        @Param("provider") provider: String,
    ): Int

    /** Replaces the hash only while it is still [oldHash] and marks the email verified if it was not; returns the rows updated. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set password_hash = :newHash, password_changed_at = :at, updated_at = :at, " +
                "email_verified_at = coalesce(email_verified_at, :at) " +
                "where id = :userId and password_hash = :oldHash and deleted_at is null and suspended_at is null",
        nativeQuery = true,
    )
    fun resetPassword(
        @Param("userId") userId: String,
        @Param("oldHash") oldHash: String,
        @Param("newHash") newHash: String,
        @Param("at") at: Instant,
    ): Int

    /** Sets the password of an active, unsuspended member without one and marks the email verified; returns the rows updated. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set password_hash = :hash, password_changed_at = :at, updated_at = :at, " +
                "email_verified_at = coalesce(email_verified_at, :at) " +
                "where id = :userId and password_hash is null and deleted_at is null and suspended_at is null",
        nativeQuery = true,
    )
    fun setFirstPassword(
        @Param("userId") userId: String,
        @Param("hash") hash: String,
        @Param("at") at: Instant,
    ): Int

    /** Marks an active member's email verified and keeps the first time; returns the rows updated. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set email_verified_at = coalesce(email_verified_at, :at), updated_at = :at " +
                "where id = :userId and deleted_at is null",
        nativeQuery = true,
    )
    fun verifyEmail(
        @Param("userId") userId: String,
        @Param("at") at: Instant,
    ): Int

    /** Deletes every linked provider; the local password row stays. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from user_identities where user_id = :userId and provider <> 'local'", nativeQuery = true)
    fun deleteLinked(
        @Param("userId") userId: String,
    ): Int
}
