package com.matoo.board.testsupport

import com.matoo.board.application.port.out.PostBusyException
import com.matoo.board.application.port.out.PostReportPort
import com.matoo.board.domain.model.ReportReason

/** Open reports in memory; [authors] maps each visible post to its author, [BUSY] stays locked. */
class FakePostReportPort(
    private val authors: Map<String, String> = emptyMap(),
) : PostReportPort {
    /** (post, member) pairs. */
    val rows = mutableSetOf<Pair<String, String>>()

    override fun lockVisible(postId: String): String? = if (postId == BUSY) throw PostBusyException() else authors[postId]

    override fun add(
        postId: String,
        reporterId: String,
        reason: ReportReason,
    ): Boolean = rows.add(postId to reporterId)

    override fun countOpen(postId: String): Long = rows.count { it.first == postId }.toLong()

    override fun settle(postId: String): Int = error("unused")

    override fun forgetMember(userId: String) {
        rows.removeAll { it.second == userId }
    }

    companion object {
        const val BUSY = "busy"
    }
}
