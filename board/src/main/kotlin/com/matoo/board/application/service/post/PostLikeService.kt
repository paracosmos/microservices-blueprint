package com.matoo.board.application.service.post

import com.matoo.board.application.port.`in`.PostLikeUseCase
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.PostBusyException
import com.matoo.board.application.port.out.PostLikePort
import com.matoo.board.application.port.out.requireActive
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.ServiceUnavailableException
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.stereotype.Service

/** Likes: the like and its post's count change in one transaction; no event and no new updatedAt, as a like is no post change. */
@Service
class PostLikeService(
    private val postLikePort: PostLikePort,
    private val memberPort: MemberPort,
    private val txExecutor: TxExecutor,
) : PostLikeUseCase {
    override suspend fun like(
        postId: String,
        userId: String,
    ) {
        checkId(postId)
        memberPort.requireActive(userId)
        busy {
            txExecutor.tx {
                postLikePort.limitLockWait()
                if (postLikePort.add(postId, userId)) {
                    // Thrown inside the block, so the like added above rolls back.
                    if (!postLikePort.countUp(postId)) throw notFound()
                } else if (!postLikePort.isVisible(postId)) {
                    throw notFound()
                }
            }
        }
    }

    override suspend fun unlike(
        postId: String,
        userId: String,
    ) {
        checkId(postId)
        memberPort.requireActive(userId)
        busy {
            txExecutor.tx {
                postLikePort.limitLockWait()
                if (postLikePort.remove(postId, userId)) {
                    postLikePort.countDown(postId)
                } else if (!postLikePort.isVisible(postId)) {
                    throw notFound()
                }
            }
        }
    }

    // A longer id would fail the VARCHAR(36) column with a server error.
    private fun checkId(postId: String) {
        if (postId.length > MAX_POST_ID) throw notFound()
    }

    private fun notFound() = DomainException(ErrorCode.NOT_FOUND, "Not Found")

    private suspend fun busy(block: suspend () -> Unit) =
        try {
            block()
        } catch (e: PostBusyException) {
            throw ServiceUnavailableException(RETRY_AFTER_SECS, e.message, e)
        }

    companion object {
        const val MAX_POST_ID = 36

        /** Seconds a client waits before retrying a like refused because its post was busy. */
        const val RETRY_AFTER_SECS = 1L
    }
}
