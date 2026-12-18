package com.matoo.board.testsupport

import com.matoo.board.application.port.out.PostBusyException
import com.matoo.board.application.port.out.PostLikePort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/** Likes in memory, without rollback: [visible] posts take likes, [hidden] ones keep theirs, [BUSY] stays locked, other ids are no post. */
class FakePostLikePort(
    private val visible: Set<String>,
    private val hidden: Set<String> = emptySet(),
) : PostLikePort {
    /** (post, member) pairs. */
    val rows = sortedSetOf(compareBy<Pair<String, String>>({ it.first }, { it.second }))
    val counts = mutableMapOf<String, Long>()

    override fun limitLockWait() = Unit

    override fun add(
        postId: String,
        userId: String,
    ): Boolean {
        refuseBusy(postId)
        if (postId !in visible && postId !in hidden) throw DomainException(ErrorCode.NOT_FOUND)
        return rows.add(postId to userId)
    }

    override fun remove(
        postId: String,
        userId: String,
    ): Boolean {
        refuseBusy(postId)
        return rows.remove(postId to userId)
    }

    override fun countUp(postId: String): Boolean = (postId in visible).also { if (it) counts.merge(postId, 1, Long::plus) }

    override fun countDown(postId: String) {
        counts.merge(postId, -1, Long::plus)
    }

    override fun isVisible(postId: String): Boolean = postId in visible

    override fun likedBy(userId: String): List<String> = rows.filter { it.second == userId }.map { it.first }

    private fun refuseBusy(postId: String) {
        if (postId == BUSY) throw PostBusyException()
    }

    companion object {
        const val BUSY = "busy"
    }
}
