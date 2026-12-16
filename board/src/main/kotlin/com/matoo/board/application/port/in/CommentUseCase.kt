package com.matoo.board.application.port.`in`

/** Command side: adds comments. Results are read back through [BoardQueryUseCase]. */
fun interface CommentUseCase {
    /** Returns the new comment's id. */
    suspend fun addComment(
        postId: String,
        userId: String,
        content: String,
    ): String
}
