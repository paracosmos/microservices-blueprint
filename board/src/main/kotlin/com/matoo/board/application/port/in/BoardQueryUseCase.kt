package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostView
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort

/** Query side: views of posts and comments; never changes state. */
interface BoardQueryUseCase {
    /** Posts created within [createdAt]. */
    suspend fun listPosts(
        page: PageQuery,
        createdAt: DateRange,
        sort: Sort<PostSort>,
    ): Page<PostView>

    /** 404 when the post does not exist or was deleted. */
    suspend fun getPost(postId: String): PostView

    /** 404 when the comment or its post does not exist or was deleted. */
    suspend fun getComment(commentId: String): CommentView

    /** 404 when the post does not exist. */
    suspend fun listComments(
        postId: String,
        page: PageQuery,
        sort: Sort<CommentSort>,
    ): Page<CommentView>
}
