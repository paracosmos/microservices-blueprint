package com.matoo.user.application.port.out

import com.matoo.user.domain.model.notification.PushSubscription

fun interface PushSubscriptionQueryPort {
    /** The member's active subscriptions, latest first. */
    fun findActiveByUserId(
        userId: String,
        limit: Int,
    ): List<PushSubscription>
}
