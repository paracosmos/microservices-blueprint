package com.matoo.user.contracts

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.matoo.core.event.dto.EventDto

/**
 * The member's public profile after a change (event-carried state transfer). [version] grows with
 * every change of one member, so a consumer keeps the highest and ignores older or repeated ones.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class MemberChangedEvent(
    val userId: String,
    /** The public display name; null once the member is purged. */
    val nickname: String?,
    /** The address of the photo shown for an active member; earlier events lack it. */
    val avatarUrl: String?,
    val status: MemberStatus,
    val version: Long,
) : EventDto

enum class MemberStatus {
    @JsonProperty("active")
    ACTIVE,

    @JsonProperty("withdrawn")
    WITHDRAWN,

    @JsonProperty("deleted")
    DELETED,
    ;

    /** The value stored and sent: active, withdrawn or deleted. */
    val value: String get() = name.lowercase()

    companion object {
        fun of(value: String): MemberStatus = entries.first { it.value == value }
    }
}
