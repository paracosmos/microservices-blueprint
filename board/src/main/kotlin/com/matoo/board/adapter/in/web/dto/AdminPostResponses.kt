package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.AdminPost
import com.matoo.board.application.model.AdminPostSummary
import io.swagger.v3.oas.annotations.media.Schema

private const val OPEN_REPORTS_NOTE = "Members' reports no administrator has dealt with; 0 for a deleted post"

@Schema(description = "A post in the administrators' list; times are epoch milliseconds")
data class AdminPostSummaryResponse(
    val id: String,
    val authorId: String,
    @field:Schema(description = NICKNAME_NOTE, nullable = true)
    val authorNickname: String?,
    val title: String,
    val createdAt: Long,
    @field:Schema(description = "Null unless an administrator or enough reports hid the post", nullable = true)
    val hiddenAt: Long?,
    @field:Schema(description = "Null unless the post was deleted, which counts before hidden", nullable = true)
    val deletedAt: Long?,
    @field:Schema(description = OPEN_REPORTS_NOTE)
    val openReports: Long,
) {
    companion object {
        fun from(post: AdminPostSummary) =
            AdminPostSummaryResponse(
                post.id,
                post.authorId,
                post.authorNickname,
                post.title,
                post.createdAt.toEpochMilli(),
                post.hiddenAt?.toEpochMilli(),
                post.deletedAt?.toEpochMilli(),
                post.openReports,
            )
    }
}

@Schema(description = "Any post with its text; times are epoch milliseconds")
data class AdminPostResponse(
    val id: String,
    val authorId: String,
    @field:Schema(description = NICKNAME_NOTE, nullable = true)
    val authorNickname: String?,
    val title: String,
    val content: String,
    val createdAt: Long,
    @field:Schema(description = "Null unless an administrator or enough reports hid the post", nullable = true)
    val hiddenAt: Long?,
    @field:Schema(description = "Null unless the post was deleted, which counts before hidden", nullable = true)
    val deletedAt: Long?,
    @field:Schema(description = OPEN_REPORTS_NOTE)
    val openReports: Long,
    @field:Schema(description = "The open reports by reason, most first")
    val reportReasons: List<ReportReasonCount>,
) {
    companion object {
        fun from(post: AdminPost): AdminPostResponse {
            val summary = AdminPostSummaryResponse.from(post.summary)
            return AdminPostResponse(
                summary.id,
                summary.authorId,
                summary.authorNickname,
                summary.title,
                post.content,
                summary.createdAt,
                summary.hiddenAt,
                summary.deletedAt,
                summary.openReports,
                post.reportReasons.map { ReportReasonCount(it.reason, it.count) },
            )
        }
    }
}

data class ReportReasonCount(
    val reason: String,
    val count: Long,
)
