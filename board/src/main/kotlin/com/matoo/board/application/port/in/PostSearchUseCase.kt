package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.Page
import com.matoo.board.application.model.PostView

/**
 * Post search over a search index in a separate store, kept as a projection of board's database. Two roles:
 * the projector ([indexPost], [rebuild]) writes the index from the current state; the query ([search])
 * reads it and changes nothing. The index only ranks matches; the posts shown are read from the database.
 */
interface PostSearchUseCase {
    /** Posts matching [text], best match first; 400 for a bad query, 503 when search is off or down. */
    suspend fun search(
        text: String,
        page: Int,
        size: Int,
    ): Page<PostView>

    /** Brings one post's document up to date: written if the post exists, removed if it was deleted. */
    suspend fun indexPost(postId: String)

    /** Builds a new index from the database and switches searches to it. Returns the posts copied. */
    suspend fun rebuild(): Long
}
