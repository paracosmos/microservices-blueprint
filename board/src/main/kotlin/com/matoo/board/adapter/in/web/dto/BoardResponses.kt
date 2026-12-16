package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.Page
import com.matoo.board.application.model.PostView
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
        fun from(post: PostView) =
            PostResponse(post.id, post.authorId, post.authorNickname, post.title, post.content, post.createdAt.toEpochMilli())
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
        fun from(comment: CommentView) =
            CommentResponse(comment.id, comment.authorId, comment.authorNickname, comment.body, comment.createdAt.toEpochMilli())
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
