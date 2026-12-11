package com.matoo.user.adapter.out.persistence.user

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

/** The queries behind the member snapshots other services receive; native, so withdrawn members are included. */
interface MemberEventJpaRepository : JpaRepository<UserEntity, String> {
    /** Raises the member's snapshot version, withdrawn members too; returns the rows updated. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "update users set profile_version = profile_version + 1 where id = :userId", nativeQuery = true)
    fun bumpProfileVersion(
        @Param("userId") userId: String,
    ): Int

    /** The member's public profile, withdrawn members too. */
    @Query(
        value =
            "select id as id, nickname as nickname, deleted_at is not null as withdrawn, profile_version as version " +
                "from users where id = :userId",
        nativeQuery = true,
    )
    fun findProfile(
        @Param("userId") userId: String,
    ): MemberProfileRow?

    /** Member ids after [after] in id order, withdrawn members too; [after] empty starts at the first. */
    @Query(value = "select id from users where id > :after order by id limit :limit", nativeQuery = true)
    fun idsAfter(
        @Param("after") after: String,
        @Param("limit") limit: Int,
    ): List<String>
}

/** A member's public profile as sent to other services. */
interface MemberProfileRow {
    fun getId(): String

    fun getNickname(): String?

    fun getWithdrawn(): Boolean

    fun getVersion(): Long
}
