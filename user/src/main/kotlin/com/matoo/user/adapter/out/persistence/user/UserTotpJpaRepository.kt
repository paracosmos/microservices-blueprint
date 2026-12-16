package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import org.springframework.data.repository.query.Param
import java.time.Instant

/**
 * Writes the second-factor columns of users (V14, V15); the auth module seals and opens the secret. "On" means
 * totp_enabled_at is set.
 */
interface UserTotpJpaRepository : Repository<UserEntity, IdType> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set totp_secret_enc = :sealed, totp_key_version = :version, totp_enabled_at = :at, " +
                "totp_last_used_step = :step, updated_at = :at " +
                "where id = :userId and deleted_at is null and totp_enabled_at is null",
        nativeQuery = true,
    )
    fun enable(
        @Param("userId") userId: String,
        @Param("sealed") sealed: String,
        @Param("version") version: Short,
        @Param("step") step: Long,
        @Param("at") at: Instant,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set totp_secret_enc = null, totp_key_version = null, totp_enabled_at = null, " +
                "totp_last_used_step = null, updated_at = :at " +
                "where id = :userId and deleted_at is null and totp_enabled_at is not null",
        nativeQuery = true,
    )
    fun disable(
        @Param("userId") userId: String,
        @Param("at") at: Instant,
    ): Int

    /** Records the step only when it is later than the last one: a code works once (RFC 6238 section 5.2). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set totp_last_used_step = :step " +
                "where id = :userId and deleted_at is null and totp_enabled_at is not null " +
                "and (totp_last_used_step is null or totp_last_used_step < :step)",
        nativeQuery = true,
    )
    fun spendStep(
        @Param("userId") userId: String,
        @Param("step") step: Long,
    ): Int

    @Query(
        value = "select id from users where id = :userId and deleted_at is null and totp_enabled_at is not null for update",
        nativeQuery = true,
    )
    fun lockEnabled(
        @Param("userId") userId: String,
    ): String?

    @Query(
        value =
            "select id as id, totp_secret_enc as sealed, totp_key_version as keyVersion from users " +
                "where totp_enabled_at is not null and totp_key_version <> :version and id > :after " +
                "order by id limit :limit",
        nativeQuery = true,
    )
    fun sealedWithOtherKeys(
        @Param("version") version: Short,
        @Param("after") after: String,
        @Param("limit") limit: Int,
    ): List<SealedRow>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value =
            "update users set totp_secret_enc = :newSealed, totp_key_version = :newVersion, updated_at = :at " +
                "where id = :userId and totp_secret_enc = :oldSealed and totp_key_version = :oldVersion",
        nativeQuery = true,
    )
    fun reseal(
        @Param("userId") userId: String,
        @Param("oldSealed") oldSealed: String,
        @Param("oldVersion") oldVersion: Short,
        @Param("newSealed") newSealed: String,
        @Param("newVersion") newVersion: Short,
        @Param("at") at: Instant,
    ): Int

    interface SealedRow {
        fun getId(): String

        fun getSealed(): String

        fun getKeyVersion(): Short
    }
}
