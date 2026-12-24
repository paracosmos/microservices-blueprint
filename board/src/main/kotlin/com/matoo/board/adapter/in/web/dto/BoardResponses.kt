package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostView
import io.swagger.v3.oas.annotations.media.Schema

internal const val NICKNAME_NOTE =
    "The author's current nickname; null until board has the member's profile, and for withdrawn or purged members"

internal const val AVATAR_NOTE = "The author's photo; null as for the nickname, or when there is none"

@Schema(description = "A post; createdAt is epoch milliseconds")
data class PostResponse(
    val id: String,
    val authorId: String,
    @field:Schema(description = NICKNAME_NOTE, nullable = true)
    val authorNickname: String?,
    @field:Schema(description = AVATAR_NOTE, nullable = true)
    val authorAvatarUrl: String?,
    val title: String,
    val content: String,
    val createdAt: Long,
    @field:Schema(description = "Members who like the post; guests may see a value up to about a minute old (shared cache)")
    val likeCount: Long,
) {
    companion object {
        fun from(post: PostView) =
            PostResponse(
                post.id,
                post.authorId,
                post.authorNickname,
                post.authorAvatarUrl,
                post.title,
                post.content,
                post.createdAt.toEpochMilli(),
                post.likeCount,
            )
    }
}

@Schema(description = "A comment; createdAt is epoch milliseconds")
data class CommentResponse(
    val id: String,
    val authorId: String,
    @field:Schema(description = NICKNAME_NOTE, nullable = true)
    val authorNickname: String?,
    @field:Schema(description = AVATAR_NOTE, nullable = true)
    val authorAvatarUrl: String?,
    val body: String,
    val createdAt: Long,
) {
    companion object {
        fun from(comment: CommentView) =
            CommentResponse(
                comment.id,
                comment.authorId,
                comment.authorNickname,
                comment.authorAvatarUrl,
                comment.body,
                comment.createdAt.toEpochMilli(),
            )
    }
}

@Schema(description = "The asked posts the member likes")
data class LikedPostsResponse(
    @field:Schema(description = "In the order asked; missing, hidden and deleted posts are left out")
    val postIds: List<String>,
)
