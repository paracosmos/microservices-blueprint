package com.matoo.user.adapter.out.persistence.push

import com.matoo.core.util.CoreUtil
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.out.PushSubscriptionCommandPort
import com.matoo.user.application.port.out.PushSubscriptionQueryPort
import com.matoo.user.domain.model.notification.PushSubscription
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Repository

@Repository
class PushSubscriptionPersistenceAdapter(
    private val pushSubscriptionJpaRepository: PushSubscriptionJpaRepository,
) : PushSubscriptionCommandPort,
    PushSubscriptionQueryPort {
    companion object {
        private const val PRUNE_BATCH = 1000
    }

    /**
     * Upsert rules:
     * - endpoint is the unique key of a browser subscription, unique globally
     * - if the endpoint exists, update p256dh/auth + active=true + userId (allows shared PCs and similar)
     * - otherwise create a new one; then delete the member's rows beyond the latest [keep]
     *
     * COMPROMISE: two first subscriptions of one endpoint at the same moment hit the unique key, and one fails;
     * the browser subscribes again on its next visit.
     */
    override fun upsert(
        userId: String,
        command: PushSubscribeCommand,
        keep: Int,
    ) {
        require(keep >= 1) { "keep must be at least 1" }
        val existing = pushSubscriptionJpaRepository.findByEndpoint(command.endpoint)
        if (existing == null) {
            pushSubscriptionJpaRepository.save(
                PushSubscriptionEntity(
                    pushSubscriptionId = CoreUtil.generateId(),
                    userId = userId,
                    endpoint = command.endpoint,
                    p256dh = command.p256dh,
                    auth = command.auth,
                    active = true,
                ),
            )
        } else {
            // Handles resubscribing an endpoint, key rotation and user changes
            existing.userId = userId
            existing.p256dh = command.p256dh
            existing.auth = command.auth
            existing.active = true
            existing.touched()
            pushSubscriptionJpaRepository.save(existing)
        }
        // The row just saved always stays.
        val extra =
            pushSubscriptionJpaRepository
                .findOtherIds(userId, command.endpoint, PageRequest.of(0, keep - 1 + PRUNE_BATCH))
                .drop(keep - 1)
        if (extra.isNotEmpty()) pushSubscriptionJpaRepository.deleteAllByIdInBatch(extra)
    }

    override fun deactivateByEndpoint(
        userId: String,
        endpoint: String,
    ) {
        val entity = pushSubscriptionJpaRepository.findByUserIdAndEndpoint(userId, endpoint) ?: return
        if (!entity.active) return
        entity.active = false
        pushSubscriptionJpaRepository.save(entity)
    }

    /**
     * Deactivates an endpoint globally when it is dead (send failed with 404/410 and similar)
     */
    override fun deactivateByEndpointGlobal(endpoint: String) {
        val entity = pushSubscriptionJpaRepository.findByEndpoint(endpoint) ?: return
        if (!entity.active) return
        entity.active = false
        pushSubscriptionJpaRepository.save(entity)
    }

    override fun findActiveByUserId(
        userId: String,
        limit: Int,
    ): List<PushSubscription> =
        pushSubscriptionJpaRepository
            .findByUserIdAndActiveIsTrueOrderByUpdatedAtDescPushSubscriptionIdDesc(userId, PageRequest.of(0, limit))
            .map(PushSubscriptionMapper::toDomain)
}
