package com.matoo.user.adapter.out.persistence.push

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface PushSubscriptionJpaRepository : JpaRepository<PushSubscriptionEntity, String> {
    fun findByEndpoint(endpoint: String): PushSubscriptionEntity?

    fun findByUserIdAndActiveIsTrueOrderByUpdatedAtDescPushSubscriptionIdDesc(
        userId: String,
        pageable: Pageable,
    ): List<PushSubscriptionEntity>

    fun findByUserIdAndEndpoint(
        userId: String,
        endpoint: String,
    ): PushSubscriptionEntity?

    /** The member's rows other than [endpoint], latest first. */
    @Query(
        "select p.pushSubscriptionId from PushSubscriptionEntity p " +
            "where p.userId = :userId and p.endpoint <> :endpoint " +
            "order by p.updatedAt desc, p.pushSubscriptionId desc",
    )
    fun findOtherIds(
        @Param("userId") userId: String,
        @Param("endpoint") endpoint: String,
        pageable: Pageable,
    ): List<String>
}
