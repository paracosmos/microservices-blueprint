package com.matoo.board.application.port.out

import com.matoo.board.application.model.AdminComment
import com.matoo.board.application.model.CommentFilter
import com.matoo.board.application.model.CommentSort
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort

/** Comments as administrators see them: deleted ones and those of hidden posts included. */
fun interface AdminCommentPort {
    fun search(
        filter: CommentFilter,
        page: PageQuery,
        sort: Sort<CommentSort>,
    ): Page<AdminComment>
}
