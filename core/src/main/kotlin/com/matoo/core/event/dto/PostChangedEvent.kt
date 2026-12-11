package com.matoo.core.event.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/** A post was created, edited or deleted. Ids only: readers load the post's current state. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class PostChangedEvent(
    val postId: String,
) : EventDto {
    companion object {
        /** The only service that may publish it. */
        const val SOURCE = "board"
    }
}
