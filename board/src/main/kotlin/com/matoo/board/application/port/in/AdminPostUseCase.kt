package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.AdminPost
import com.matoo.board.application.model.AdminPostSummary
import com.matoo.board.application.model.PostFilter
import com.matoo.board.application.model.PostSort
import com.matoo.core.audit.Reason
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort

/**
 * Moderation of posts. Callers must have checked the admin role; a withdrawn or suspended admin is
 * refused here. Each change is written with its audit entry; 404 for a missing or deleted post.
 */
interface AdminPostUseCase {
    suspend fun search(
        adminId: String,
        filter: PostFilter,
        page: PageQuery,
        sort: Sort<PostSort>,
    ): Page<AdminPostSummary>

    /** Deleted posts included. */
    suspend fun get(
        adminId: String,
        postId: String,
    ): AdminPost

    /** Replaces title and content; the author stays the same and a hidden post stays hidden. Nothing changes for the same text. */
    suspend fun edit(
        adminId: String,
        postId: String,
        title: String,
        content: String,
    )

    /** Takes the post off every public page and the search index. Settles its open reports, also when it is hidden already. */
    suspend fun hide(
        adminId: String,
        postId: String,
        reason: Reason,
    )

    /** Undoes [hide] and settles the open reports. Nothing changes when the post is visible. */
    suspend fun unhide(
        adminId: String,
        postId: String,
        reason: Reason,
    )

    /** Settles the open reports and shows the post again if they hid it. Nothing changes without open reports. */
    suspend fun dismissReports(
        adminId: String,
        postId: String,
        reason: Reason,
    )

    /** Removes the post with its comments. */
    suspend fun remove(
        adminId: String,
        postId: String,
    )
}
