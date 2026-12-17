package com.matoo.board.domain.model

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import java.time.Instant

data class Comment(
    val commentId: IdType,
    val postId: IdType,
    val userId: IdType,
    val content: String,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
) {
    companion object {
        /** A new comment with its text checked by [BoardText]. */
        fun create(
            commentId: IdType,
            postId: IdType,
            userId: IdType,
            content: String,
            createdAt: Instant,
        ) = Comment(commentId, postId, userId, BoardText.comment(content), createdAt)
    }

    fun assertOwnedBy(userId: IdType) {
        if (this.userId != userId) throw DomainException(ErrorCode.FORBIDDEN, "Forbidden")
    }
}
