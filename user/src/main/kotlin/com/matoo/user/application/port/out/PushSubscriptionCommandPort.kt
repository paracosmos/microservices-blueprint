package com.matoo.user.application.port.out

import com.matoo.user.application.model.PushSubscribeCommand

interface PushSubscriptionCommandPort {
    /**
     * Saves the subscription as active for [userId] and deletes the member's rows beyond the latest [keep].
     * An endpoint seen before moves to this member with the new keys.
     */
    fun upsert(
        userId: String,
        command: PushSubscribeCommand,
        keep: Int,
    )

    /** Deactivates the endpoint if it belongs to [userId]. */
    fun deactivateByEndpoint(
        userId: String,
        endpoint: String,
    )

    /** Deactivates the endpoint whoever holds it. */
    fun deactivateByEndpointGlobal(endpoint: String)
}
