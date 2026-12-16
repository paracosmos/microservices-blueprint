package com.matoo.core.event.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * The member's public profile after a change (event-carried state transfer). [version] grows with
 * every change of one member, so a consumer keeps the highest and ignores older or repeated ones.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class MemberChangedEvent(
    val userId: String,
    /** The public display name; null once the member is purged. */
    val nickname: String?,
    val status: MemberStatus,
    val version: Long,
) : EventDto {
    companion object {
        /** The envelope source of member events: only user publishes them. */
        const val SOURCE = "user"
    }
}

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
