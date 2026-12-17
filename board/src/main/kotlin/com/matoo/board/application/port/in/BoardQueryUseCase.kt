package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostView
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery

/** Query side: views of posts and comments; never changes state. */
interface BoardQueryUseCase {
    /** Posts created within [createdAt], newest first. */
    suspend fun listPosts(
        page: PageQuery,
        createdAt: DateRange,
    ): Page<PostView>

    /** 404 when the post does not exist or was deleted. */
    suspend fun getPost(postId: String): PostView

    /** 404 when the comment or its post does not exist or was deleted. */
    suspend fun getComment(commentId: String): CommentView

    /** Oldest first; 404 when the post does not exist. */
    suspend fun listComments(
        postId: String,
        page: PageQuery,
    ): Page<CommentView>
}
