package com.matoo.board.application.model

import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.SearchText
import java.time.Instant

enum class CommentStatus(
    val value: String,
) {
    VISIBLE("visible"),
    DELETED("deleted"),
}

/** Any comment as administrators list it; [authorNickname] as in [PostView]. */
data class AdminComment(
    val id: String,
    val postId: String,
    val authorId: String,
    val authorNickname: String?,
    val body: String,
    val createdAt: Instant,
    val deletedAt: Instant? = null,
)

/** Which comments to list; null matches all. */
data class CommentFilter(
    val status: CommentStatus? = null,
    val postId: String? = null,
    val authorId: String? = null,
    /** Part of the comment. */
    val body: SearchText? = null,
    val period: DateRange = DateRange.ALL,
)
