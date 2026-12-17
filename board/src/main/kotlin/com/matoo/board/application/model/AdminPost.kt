package com.matoo.board.application.model

import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.SearchText
import java.time.Instant

/** A deleted post counts as deleted, hidden or not. */
enum class PostStatus(
    val value: String,
) {
    VISIBLE("visible"),
    HIDDEN("hidden"),
    DELETED("deleted"),
}

/** Any post as administrators list it; [authorNickname] as in [PostView]. */
data class AdminPostSummary(
    val id: String,
    val authorId: String,
    val authorNickname: String?,
    val title: String,
    val createdAt: Instant,
    val hiddenAt: Instant? = null,
    val deletedAt: Instant? = null,
)

data class AdminPost(
    val summary: AdminPostSummary,
    val content: String,
)

/** Which posts to list; null matches all. */
data class PostFilter(
    val status: PostStatus? = null,
    val authorId: String? = null,
    /** Part of the title. */
    val title: SearchText? = null,
    val period: DateRange = DateRange.ALL,
)
