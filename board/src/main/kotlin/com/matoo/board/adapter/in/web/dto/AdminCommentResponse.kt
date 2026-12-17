package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.AdminComment
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "A comment in the administrators' list; times are epoch milliseconds")
data class AdminCommentResponse(
    val id: String,
    val postId: String,
    val authorId: String,
    @field:Schema(description = NICKNAME_NOTE, nullable = true)
    val authorNickname: String?,
    val body: String,
    val createdAt: Long,
    @field:Schema(description = "Null unless the comment was deleted, also with its post", nullable = true)
    val deletedAt: Long?,
) {
    companion object {
        fun from(comment: AdminComment) =
            AdminCommentResponse(
                comment.id,
                comment.postId,
                comment.authorId,
                comment.authorNickname,
                comment.body,
                comment.createdAt.toEpochMilli(),
                comment.deletedAt?.toEpochMilli(),
            )
    }
}
