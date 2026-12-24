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
    /** Members' reports no administrator has dealt with; none once deleted. */
    val openReports: Long = 0,
)

data class AdminPost(
    val summary: AdminPostSummary,
    val content: String,
    /** The open reports by reason, most first. */
    val reportReasons: List<ReasonCount> = emptyList(),
)

data class ReasonCount(
    val reason: String,
    val count: Long,
)

/** Which posts to list; null matches all. */
data class PostFilter(
    val status: PostStatus? = null,
    val authorId: String? = null,
    /** Only posts with open reports, which leaves deleted ones out. */
    val reported: Boolean = false,
    /** Part of the title. */
    val title: SearchText? = null,
    val period: DateRange = DateRange.ALL,
)
