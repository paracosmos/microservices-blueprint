package com.matoo.board.domain.model

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import java.time.Instant

data class Post(
    val postId: IdType,
    val userId: IdType,
    val title: String,
    val content: String,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
) {
    companion object {
        /** A new post with its text checked by [BoardText]. */
        fun create(
            postId: IdType,
            userId: IdType,
            title: String,
            content: String,
            createdAt: Instant,
        ) = Post(postId, userId, BoardText.title(title), BoardText.content(content), createdAt)
    }

    fun assertOwnedBy(userId: IdType) {
        if (this.userId != userId) throw DomainException(ErrorCode.FORBIDDEN, "Forbidden")
    }

    fun editBy(
        userId: IdType,
        title: String,
        content: String,
    ): Post {
        assertOwnedBy(userId)
        return copy(title = BoardText.title(title), content = BoardText.content(content), updatedAt = Instant.now())
    }
}
