package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.Page
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "A post; createdAt is epoch milliseconds")
data class PostResponse(
    val id: String,
    val authorId: String,
    val title: String,
    val content: String,
    val createdAt: Long,
) {
    companion object {
        fun from(post: Post) = PostResponse(post.postId, post.userId, post.title, post.content, post.createdAt.epochMillis())
    }
}

@Schema(description = "A comment; createdAt is epoch milliseconds")
data class CommentResponse(
    val id: String,
    val authorId: String,
    val body: String,
    val createdAt: Long,
) {
    companion object {
        fun from(comment: Comment) = CommentResponse(comment.commentId, comment.userId, comment.content, comment.createdAt.epochMillis())
    }
}

@Schema(description = "One page of items with the total across all pages")
data class PageResponse<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
) {
    companion object {
        fun <S, T> from(
            page: Page<S>,
            map: (S) -> T,
        ) = PageResponse(page.items.map(map), page.page, page.size, page.totalElements)
    }
}

// Stored rows always carry createdAt; a missing one is a bug, not an empty value.
private fun java.time.Instant?.epochMillis(): Long = checkNotNull(this) { "createdAt is not set" }.toEpochMilli()
