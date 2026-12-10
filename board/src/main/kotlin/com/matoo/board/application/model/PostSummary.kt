package com.matoo.board.application.model

import com.matoo.core.constant.IdType
import java.time.Instant

/**
 * Post list item. Exposes the comment count only, not comment bodies.
 * Shown in the public (unauthenticated) list, so it does not include the author's internal id (userId).
 */
data class PostSummary(
    val postId: IdType,
    val title: String,
    val createdAt: Instant?,
    val commentCount: Long,
)
