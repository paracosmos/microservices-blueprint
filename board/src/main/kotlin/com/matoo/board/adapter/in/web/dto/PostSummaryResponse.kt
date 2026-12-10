package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.PostSummary
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(description = "Post list item (no body, with comment count)")
data class PostSummaryResponse(
    val postId: String,
    val title: String,
    val createdAt: Instant?,
    val commentCount: Long,
) {
    companion object {
        fun from(summary: PostSummary) =
            PostSummaryResponse(
                postId = summary.postId,
                title = summary.title,
                createdAt = summary.createdAt,
                commentCount = summary.commentCount,
            )
    }
}
