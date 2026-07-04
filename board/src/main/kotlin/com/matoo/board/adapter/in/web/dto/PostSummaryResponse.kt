package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.PostSummary
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(description = "게시글 목록 항목 (본문 제외, 댓글 수 포함)")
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
