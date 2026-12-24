package com.matoo.board.application.port.out

import com.matoo.board.domain.model.ReportReason
import com.matoo.core.constant.IdType

/** Command side: members' reports of posts, written in the caller's transaction. */
interface PostReportPort {
    /**
     * The author of a visible post, whose row stays locked until the transaction ends; null for a hidden, deleted or
     * missing one. Throws [PostBusyException] after waiting too long for the row.
     */
    fun lockVisible(postId: IdType): IdType?

    /** Adds an open report unless the member reported the post before; whether it added it. */
    fun add(
        postId: IdType,
        reporterId: IdType,
        reason: ReportReason,
    ): Boolean

    /** Reports of the post no administrator has dealt with. */
    fun countOpen(postId: IdType): Long

    /** Marks the post's open reports as dealt with; how many there were. */
    fun settle(postId: IdType): Int

    /** Removes every report of a purged member; a post they hid stays hidden. */
    fun forgetMember(userId: IdType)
}
