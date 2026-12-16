package com.matoo.board.application.port.`in`

/** The projector that keeps the search index from board's database (driven by post events and the rebuild command). */
interface PostIndexUseCase {
    /** Brings one post's document up to date: written if the post exists, removed if it was deleted. */
    suspend fun indexPost(postId: String)

    /** Builds a new index from the database and switches searches to it. Returns the posts copied. */
    suspend fun rebuild(): Long
}
