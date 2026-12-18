package com.matoo.board.application.port.`in`

/**
 * Command side: a member's like of a post. Both calls are idempotent; NOT_FOUND for a missing, hidden or deleted post
 * (an unlike also works on a post hidden since), SERVICE_UNAVAILABLE with Retry-After while the post row is busy.
 */
interface PostLikeUseCase {
    suspend fun like(
        postId: String,
        userId: String,
    )

    suspend fun unlike(
        postId: String,
        userId: String,
    )
}
