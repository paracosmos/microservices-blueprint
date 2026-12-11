package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.Page
import com.matoo.board.application.model.PostView
import com.matoo.core.support.query.DateRange

/** Query side: views of posts and comments; never changes state. */
interface BoardQueryUseCase {
    /** Newest first; [size] 0 means the default. */
    suspend fun listPosts(
        page: Int,
        size: Int,
        createdAt: DateRange? = null,
    ): Page<PostView>

    /** 404 when the post does not exist or was deleted. */
    suspend fun getPost(postId: String): PostView

    /** 404 when the comment or its post does not exist or was deleted. */
    suspend fun getComment(commentId: String): CommentView

    /** Oldest first; 404 when the post does not exist. */
    suspend fun listComments(
        postId: String,
        page: Int,
        size: Int,
    ): Page<CommentView>
}
