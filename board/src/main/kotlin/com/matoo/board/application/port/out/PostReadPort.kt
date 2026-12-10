package com.matoo.board.application.port.out

import com.matoo.board.application.model.PostSummary
import com.matoo.board.application.model.PostWithComments
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.DateRange

/**
 * Read-only query port.
 * - List: needs comment counts, implemented as a QueryDSL aggregate query.
 * - Detail: reads the post + comments as projections.
 */
interface PostReadPort {
    fun findSummaries(
        limit: Int,
        offset: Long,
        createdAt: DateRange? = null,
    ): List<PostSummary>

    fun findDetail(postId: IdType): PostWithComments?
}
