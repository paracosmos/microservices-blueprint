package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.AdminComment
import com.matoo.board.application.model.CommentFilter
import com.matoo.board.application.model.CommentSort
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort

/**
 * Moderation of comments. Callers must have checked the admin role; a withdrawn or suspended admin is
 * refused here.
 */
interface AdminCommentUseCase {
    suspend fun search(
        adminId: String,
        filter: CommentFilter,
        page: PageQuery,
        sort: Sort<CommentSort>,
    ): Page<AdminComment>

    /** Removes the comment and writes the audit entry; 404 when missing or deleted. */
    suspend fun remove(
        adminId: String,
        commentId: String,
    )
}
