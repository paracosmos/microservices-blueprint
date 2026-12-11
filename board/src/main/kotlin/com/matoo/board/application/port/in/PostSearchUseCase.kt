package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.Page
import com.matoo.board.application.model.PostView

/**
 * Query side of post search: the search index (a projection in a separate store) ranks the matches, and the
 * posts shown are read from the database. Changes nothing, not even a stale document; [PostIndexUseCase] keeps
 * the index.
 */
fun interface PostSearchUseCase {
    /** Posts matching [text], best match first; 400 for a bad query, 503 when search is off or down. */
    suspend fun search(
        text: String,
        page: Int,
        size: Int,
    ): Page<PostView>
}
