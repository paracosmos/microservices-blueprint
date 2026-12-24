package com.matoo.board.application.port.out

import com.matoo.board.application.model.AdminPost
import com.matoo.board.application.model.AdminPostSummary
import com.matoo.board.application.model.PostFilter
import com.matoo.board.application.model.PostSort
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import java.time.Instant

/** Posts as administrators see them: hidden and deleted ones included. */
interface AdminPostPort {
    fun find(id: IdType): AdminPost?

    fun search(
        filter: PostFilter,
        page: PageQuery,
        sort: Sort<PostSort>,
    ): Page<AdminPostSummary>

    /** The post, hidden or not, locked until the transaction ends; null when missing or deleted. */
    fun lock(id: IdType): LockedPost?

    fun setText(
        id: IdType,
        title: String,
        content: String,
    )

    /** Hides the post from [at], or shows it again for null. */
    fun setHidden(
        id: IdType,
        at: Instant?,
    )

    data class LockedPost(
        val authorId: IdType,
        val hidden: Boolean,
        val title: String,
        val content: String,
    )
}
