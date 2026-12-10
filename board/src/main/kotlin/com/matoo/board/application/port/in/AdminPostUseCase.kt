package com.matoo.board.application.port.`in`

import com.matoo.board.domain.model.Post

/** Moderation by administrators; callers must have checked the admin role. */
fun interface AdminPostUseCase {
    /** Removes any post with its comments and returns it; 404 when missing. */
    suspend fun remove(postId: String): Post
}
