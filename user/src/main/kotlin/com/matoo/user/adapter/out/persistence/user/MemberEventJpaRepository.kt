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

    /** Locks the member's row until the transaction ends, withdrawn members too; returns its id, or null. */
    @Query(value = "select id from users where id = :userId for update", nativeQuery = true)
    fun lock(
        @Param("userId") userId: String,
    ): String?

    /** The uploaded photo's address, once its file is stored. */
    @Query(value = "select url from user_avatars where user_id = :userId and ready = true", nativeQuery = true)
    fun findUpload(
        @Param("userId") userId: String,
    ): String?

    /** The photos the linked providers gave, the provider linked last first. */
    @Query(
        value =
            "select provider as provider, cast(provider_picture as varchar) as url from user_identities " +
                "where user_id = :userId and provider_picture is not null order by created_at desc, provider",
        nativeQuery = true,
    )
    fun findProviderPhotos(
        @Param("userId") userId: String,
    ): List<ProviderPhotoRow>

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

/** The photo of a linked provider. */
interface ProviderPhotoRow {
    fun getProvider(): String

    fun getUrl(): String
}

/** A member's public profile as sent to other services. */
interface MemberProfileRow {
    fun getId(): String

    fun getNickname(): String?

    fun getWithdrawn(): Boolean

    fun getVersion(): Long
}
