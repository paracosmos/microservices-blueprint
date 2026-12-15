package com.matoo.user.adapter.out.persistence.user

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface MfaRecoveryCodeJpaRepository : JpaRepository<MfaRecoveryCodeEntity, MfaRecoveryCodeEntity.Key> {
    @Query("select count(c) from MfaRecoveryCodeEntity c where c.userId = :userId and c.usedAt is null")
    fun countUnused(
        @Param("userId") userId: String,
    ): Long

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from mfa_recovery_codes where user_id in (:ids)", nativeQuery = true)
    fun deleteByUsers(
        @Param("ids") ids: Collection<String>,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "delete from mfa_recovery_codes where user_id = :userId", nativeQuery = true)
    fun deleteByUser(
        @Param("userId") userId: String,
    ): Int

    /** Marks one unused code as used; one conditional update, so two requests with the same code cannot both win. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update mfa_recovery_codes set used_at = :at " +
                "where user_id = :userId and code_hash = :hash and used_at is null",
        nativeQuery = true,
    )
    fun spend(
        @Param("userId") userId: String,
        @Param("hash") hash: String,
        @Param("at") at: Instant,
    ): Int
}
