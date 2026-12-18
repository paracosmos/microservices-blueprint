package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostView
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort

/** Most posts one liked-posts query may name. */
const val MAX_LIKED_QUERY = 50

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

    /**
     * Which of [postIds] the member likes, in the order asked, each once; missing, hidden and deleted posts are left out.
     * BAD_REQUEST without an id or with more than [MAX_LIKED_QUERY] different ones.
     */
    suspend fun likedPosts(
        userId: String,
        postIds: List<String>,
    ): List<String>

    /** 404 when the post does not exist. */
    suspend fun listComments(
        postId: String,
        page: PageQuery,
        sort: Sort<CommentSort>,
    ): Page<CommentView>
}
