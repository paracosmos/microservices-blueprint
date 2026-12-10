package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.Page
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.core.support.query.DateRange

interface BoardQueryUseCase {
    /** Newest first; [size] 0 means the default. */
    suspend fun listPosts(
        page: Int,
        size: Int,
        createdAt: DateRange? = null,
    ): Page<Post>

    /** 404 when the post does not exist or was deleted. */
    suspend fun getPost(postId: String): Post

    /** Oldest first; 404 when the post does not exist. */
    suspend fun listComments(
        postId: String,
        page: Int,
        size: Int,
    ): Page<Comment>
}
