package com.matoo.user.contracts

import com.matoo.core.event.dto.EventTopic

/** Event types that user publishes on [UserEvents.STREAM]. */
enum class UserEventTopic(
    override val value: String,
) : EventTopic {
    /** Payload: [MemberChangedEvent]. */
    MEMBER_CHANGED("user.member.changed"),
}
