package com.matoo.user.application.port.out

import com.matoo.user.domain.model.notification.PushSubscription

/** What the push service said about one message. */
enum class PushDelivery {
    DELIVERED,

    /** Push is off; nothing was sent. */
    SKIPPED,

    /** The subscription expired or was removed (404 or 410, RFC 8030 section 7.3). */
    GONE,
}

fun interface WebPushSenderPort {
    /** Encrypts and sends one message; throws when the push service fails otherwise. */
    suspend fun send(
        subscription: PushSubscription,
        payloadJson: String,
    ): PushDelivery
}
