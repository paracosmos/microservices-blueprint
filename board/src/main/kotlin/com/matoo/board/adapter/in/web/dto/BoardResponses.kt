package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.Page
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import io.swagger.v3.oas.annotations.media.Schema

private const val NICKNAME_NOTE =
    "The author's current nickname; null until board has the member's profile, and for withdrawn or purged members"

@Schema(description = "A post; createdAt is epoch milliseconds")
data class PostResponse(
    val id: String,
    val authorId: String,
    @field:Schema(description = NICKNAME_NOTE, nullable = true)
    val authorNickname: String?,
    val title: String,
    val content: String,
    val createdAt: Long,
) {
    companion object {
        /** [nicknames] maps author ids to their current nicknames. */
        fun from(
            post: Post,
            nicknames: Map<String, String>,
        ) = PostResponse(post.postId, post.userId, nicknames[post.userId], post.title, post.content, post.createdAt.epochMillis())
    }
}

@Schema(description = "A comment; createdAt is epoch milliseconds")
data class CommentResponse(
    val id: String,
    val authorId: String,
    @field:Schema(description = NICKNAME_NOTE, nullable = true)
    val authorNickname: String?,
    val body: String,
    val createdAt: Long,
) {
    companion object {
        /** [nicknames] maps author ids to their current nicknames. */
        fun from(
            comment: Comment,
            nicknames: Map<String, String>,
        ) = CommentResponse(
            comment.commentId,
            comment.userId,
            nicknames[comment.userId],
            comment.content,
            comment.createdAt.epochMillis(),
        )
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
