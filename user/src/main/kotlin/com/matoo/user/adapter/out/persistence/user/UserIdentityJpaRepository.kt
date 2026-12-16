package com.matoo.user.adapter.out.persistence.user

import com.matoo.user.adapter.out.persistence.provider.ProviderEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

/** Changes of a member's sign-in methods: the row lock that orders them, and unlinking. */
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
}
