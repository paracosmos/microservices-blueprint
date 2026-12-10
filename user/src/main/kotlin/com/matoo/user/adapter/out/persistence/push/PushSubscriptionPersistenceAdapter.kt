package com.matoo.user.adapter.out.persistence.push

import com.matoo.core.util.CoreUtil
import com.matoo.user.application.model.PushSubscribeCommand
import com.matoo.user.application.port.out.PushSubscriptionCommandPort
import com.matoo.user.application.port.out.PushSubscriptionQueryPort
import com.matoo.user.domain.model.notification.PushSubscription
import org.springframework.stereotype.Repository

@Repository
class PushSubscriptionPersistenceAdapter(
    private val pushSubscriptionJpaRepository: PushSubscriptionJpaRepository,
) : PushSubscriptionCommandPort,
    PushSubscriptionQueryPort {
    /**
     * Upsert rules:
     * - endpoint is the unique key of a browser subscription, unique globally (recommended)
     * - if the endpoint exists, update p256dh/auth + active=true + userId (allows shared PCs and similar)
     * - otherwise create a new one
     */
    override fun upsert(
        userId: String,
        command: PushSubscribeCommand,
    ) {
        val existing = pushSubscriptionJpaRepository.findByEndpoint(command.endpoint)
        if (existing == null) {
            val entity =
                PushSubscriptionEntity(
                    pushSubscriptionId = CoreUtil.generateId(), // ULID (26) generator
                    userId = userId,
                    endpoint = command.endpoint,
                    p256dh = command.p256dh,
                    auth = command.auth,
                    active = true,
                )
            pushSubscriptionJpaRepository.save(entity)
            return
        }
        // Handles resubscribing an endpoint, key rotation and user changes
        existing.userId = userId
        existing.p256dh = command.p256dh
        existing.auth = command.auth
        existing.active = true
        // A managed entity is flushed without save,
        // but keeping it explicit does no harm
        pushSubscriptionJpaRepository.save(existing)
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

    override fun findActiveByUserId(userId: String): List<PushSubscription> =
        pushSubscriptionJpaRepository
            .findAllByUserIdAndActiveIsTrue(userId)
            .map(PushSubscriptionMapper::toDomain)
}
