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
