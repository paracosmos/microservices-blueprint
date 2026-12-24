package com.matoo.board.application.port.out

import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostView
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort

/**
 * Query side: views for the post and comment pages and for search, each with its author's current
 * nickname and photo from the author copy. Deleted rows and hidden posts are never returned, and neither are their comments.
 */
interface PostReadPort {
    fun findPost(postId: IdType): PostView?

    /** Whether the post is live: neither deleted nor hidden. */
    fun postExists(postId: IdType): Boolean

    fun findPosts(
        page: PageQuery,
        createdAt: DateRange,
        sort: Sort<PostSort>,
    ): List<PostView>

    fun countPosts(createdAt: DateRange): Long

    fun findComment(commentId: IdType): CommentView?

    fun findComments(
        postId: IdType,
        page: PageQuery,
        sort: Sort<CommentSort>,
    ): List<CommentView>

    fun countComments(postId: IdType): Long

    /** The live posts among [ids], in any order. */
    fun findPostsByIds(ids: Collection<IdType>): List<PostView>

    /** The live posts among [postIds] that [userId] likes, in any order. */
    fun findLikedPostIds(
        userId: IdType,
        postIds: Collection<IdType>,
    ): List<IdType>

    /** Live posts with an id after [after], in id order (keyset paging for the search index). */
    fun findPostsAfter(
        after: IdType?,
        limit: Int,
    ): List<PostView>
}
