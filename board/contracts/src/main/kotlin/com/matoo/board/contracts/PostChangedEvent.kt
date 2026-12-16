package com.matoo.board.contracts

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.matoo.core.event.dto.EventDto

/** A post was created, edited or deleted. Ids only: readers load the post's current state. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class PostChangedEvent(
    val postId: String,
) : EventDto
