package com.matoo.board.application.port.`in`

/** Command side: moderation by administrators; callers must have checked the admin role, a withdrawn admin is refused here. */
fun interface AdminPostUseCase {
    /** Removes any post with its comments; returns its author's id for the audit log. 404 when missing. */
    suspend fun remove(
        postId: String,
        adminId: String,
    ): String
}
