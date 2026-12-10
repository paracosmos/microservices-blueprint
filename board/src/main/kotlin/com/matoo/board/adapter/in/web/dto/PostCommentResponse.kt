package com.matoo.board.adapter.`in`.web.dto

import com.matoo.board.application.model.PostWithComments
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

/**
 * Public (unauthenticated) detail response. Like [PostSummaryResponse], it does not expose the author's internal id (userId).
 */
@Schema(description = "Post detail response (body + comments, the author's internal id is not exposed)")
data class PostCommentResponse(
    val post: PostView,
    val comments: List<CommentView>,
) {
    data class PostView(
        val postId: String,
        val title: String,
        val content: String,
        val createdAt: Instant?,
        val updatedAt: Instant?,
    )

    data class CommentView(
        val commentId: String,
        val content: String,
        val createdAt: Instant?,
    )

    companion object {
        fun from(detail: PostWithComments) =
            PostCommentResponse(
                post =
                    PostView(
                        postId = detail.post.postId,
                        title = detail.post.title,
                        content = detail.post.content,
                        createdAt = detail.post.createdAt,
                        updatedAt = detail.post.updatedAt,
                    ),
                comments =
                    detail.comments.map {
                        CommentView(
                            commentId = it.commentId,
                            content = it.content,
                            createdAt = it.createdAt,
                        )
                    },
            )
    }
}
