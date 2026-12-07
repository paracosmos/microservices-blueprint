package com.matoo.board.application.port.`in`

import com.matoo.board.domain.model.Comment

fun interface CommentUseCase {
    suspend fun addComment(
        postId: String,
        userId: String,
        content: String,
    ): Comment
}
