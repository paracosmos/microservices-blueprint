package com.matoo.board.application.port.`in`

/** Command side: members' reports of posts. */
fun interface PostReportUseCase {
    /**
     * Keeps the member's first report; repeating it changes nothing. Enough open reports hide the post until an
     * administrator decides. BAD_REQUEST for an unknown reason, FORBIDDEN for the member's own post, NOT_FOUND for a
     * missing, hidden or deleted one, SERVICE_UNAVAILABLE with Retry-After while the post row is busy.
     */
    suspend fun report(
        postId: String,
        userId: String,
        reason: String,
    )
}
