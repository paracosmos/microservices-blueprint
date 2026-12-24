package com.matoo.board.application.service

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.model.InvalidSnapshotException
import com.matoo.board.application.port.`in`.AuthorUseCase
import com.matoo.board.application.port.out.AuthorProfilePort
import com.matoo.board.application.port.out.PostLikePort
import com.matoo.board.application.port.out.PostReportPort
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.contracts.MemberStatus
import org.springframework.stereotype.Service

@Service
class AuthorService(
    private val authorProfilePort: AuthorProfilePort,
    private val postLikePort: PostLikePort,
    private val postReportPort: PostReportPort,
    private val txExecutor: TxExecutor,
) : AuthorUseCase {
    companion object {
        /** The longest nickname user accepts. */
        const val MAX_NICKNAME = 50

        /** The longest photo address user keeps, and the width of the stored column. */
        const val MAX_AVATAR_URL = 2048
    }

    override suspend fun apply(snapshot: AuthorSnapshot): Boolean {
        invalidReason(snapshot)?.let { throw InvalidSnapshotException(it) }
        val stored = txExecutor.tx { authorProfilePort.apply(snapshot) }
        // On every delivery, not only the first: a failed cleanup is retried with the same event.
        if (snapshot.status == MemberStatus.DELETED) {
            forgetLikes(snapshot.userId)
            txExecutor.tx { postReportPort.forgetMember(snapshot.userId) }
        }
        return stored
    }

    /**
     * One short transaction per like, in post id order so two cleanups lock posts in the same order. A like already
     * gone is not uncounted again, so a repeated cleanup is harmless.
     */
    private suspend fun forgetLikes(userId: String) {
        for (postId in txExecutor.readTx { postLikePort.likedBy(userId) }) {
            txExecutor.tx { if (postLikePort.remove(postId, userId)) postLikePort.countDown(postId) }
        }
    }

    private fun invalidReason(snapshot: AuthorSnapshot): String? {
        val nickname = snapshot.nickname
        return when {
            snapshot.version < 1 -> "version must be positive: ${snapshot.version}"

            snapshot.status == MemberStatus.DELETED && nickname != null -> "a purged member keeps no nickname"

            snapshot.status != MemberStatus.DELETED && nickname == null -> "a ${snapshot.status.value} member needs a nickname"

            nickname != null && nickname.codePointCount(
                0,
                nickname.length,
            ) > MAX_NICKNAME -> "nickname longer than $MAX_NICKNAME characters"

            (snapshot.avatarUrl?.length ?: 0) > MAX_AVATAR_URL -> "photo address longer than $MAX_AVATAR_URL characters"

            else -> null
        }
    }
}
