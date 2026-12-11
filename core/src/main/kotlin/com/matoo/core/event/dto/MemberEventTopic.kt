package com.matoo.core.event.dto

/** Event types that user publishes on [EventStreams.USER_EVENTS]. */
enum class MemberEventTopic(
    override val value: String,
) : EventTopic {
    MEMBER_CHANGED("user.member.changed"),
}
