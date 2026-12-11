package com.matoo.board.application.port.`in`

/** Command side: changes posts. Results are read back through [BoardQueryUseCase]. */
interface PostUseCase {
    /** Returns the new post's id. */
    suspend fun create(
        userId: String,
        title: String,
        content: String,
    ): String

    suspend fun update(
        postId: String,
        userId: String,
        title: String,
        content: String,
    )

    suspend fun delete(
        postId: String,
        userId: String,
    )
}
