package com.matoo.board.application.port.out

import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.DateRange

/** Read-only queries for the public post and comment pages; deleted rows are never returned. */
interface PostReadPort {
    fun findPost(postId: IdType): Post?

    fun findPosts(
        limit: Int,
        offset: Long,
        createdAt: DateRange? = null,
    ): List<Post>

    fun countPosts(createdAt: DateRange? = null): Long

    fun findComments(
        postId: IdType,
        limit: Int,
        offset: Long,
    ): List<Comment>

    fun countComments(postId: IdType): Long

    /** The live posts among [ids], in any order. */
    fun findPostsByIds(ids: Collection<IdType>): List<Post>

    /** Live posts with an id after [after], in id order (keyset paging for the search index). */
    fun findPostsAfter(
        after: IdType?,
        limit: Int,
    ): List<Post>
}
