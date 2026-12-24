package com.matoo.user.adapter.out.persistence.avatar

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface UserAvatarJpaRepository : JpaRepository<UserAvatarEntity, String> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserAvatarEntity a set a.url = :url, a.ready = true, a.updatedAt = :at where a.userId = :userId")
    fun finish(
        @Param("userId") userId: String,
        @Param("url") url: String,
        @Param("at") at: Instant,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserAvatarEntity a set a.ready = false, a.updatedAt = :at where a.userId = :userId")
    fun hide(
        @Param("userId") userId: String,
        @Param("at") at: Instant,
    ): Int

    // Native: the @SQLRestriction on users would take a withdrawn member for a purged one.
    @Query(
        value =
            "select a.* from user_avatars a where a.user_id > :after " +
                "and not exists (select 1 from users u where u.id = a.user_id) order by a.user_id limit :limit",
        nativeQuery = true,
    )
    fun orphaned(
        @Param("after") after: String,
        @Param("limit") limit: Int,
    ): List<UserAvatarEntity>
}
