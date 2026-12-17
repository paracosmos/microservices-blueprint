package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.PostView
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText

/**
 * Query side of post search: the search index (a projection in a separate store) ranks the matches, and the
 * posts shown are read from the database. Changes nothing, not even a stale document; [PostIndexUseCase] keeps
 * the index.
 */
fun interface PostSearchUseCase {
    /** Posts created within [createdAt] that match [text], best match first; 400 for a page too deep, 503 when search is off or down. */
    suspend fun search(
        text: SearchText,
        page: PageQuery,
        createdAt: DateRange,
    ): Page<PostView>
}
