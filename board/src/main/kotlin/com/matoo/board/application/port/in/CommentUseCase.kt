package com.matoo.board.application.port.`in`

/** Command side: adds and removes comments. Results are read back through [BoardQueryUseCase]. */
interface CommentUseCase {
    /** Returns the new comment's id. */
    suspend fun addComment(
        postId: String,
        userId: String,
        content: String,
    ): String

    /** Removes the caller's own comment; 404 unless it is on that visible post. */
    suspend fun deleteComment(
        postId: String,
        commentId: String,
        userId: String,
    )
}
