package com.matoo.board.adapter.out.persistence.like

import com.matoo.board.adapter.out.persistence.post.PostJpaRepository
import com.matoo.board.application.port.out.PostBusyException
import com.matoo.board.application.port.out.PostLikePort
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.dao.CannotAcquireLockException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component
import java.sql.SQLException

/** PostgreSQL likes; a post row locked past [LOCK_TIMEOUT_MS] is [PostBusyException] and counts in [LOCK_TIMEOUTS]. */
@Component
class PostLikePersistenceAdapter(
    private val likes: PostLikeJpaRepository,
    private val posts: PostJpaRepository,
    meterRegistry: MeterRegistry,
) : PostLikePort {
    private val log = LoggerFactory.getLogger(javaClass)

    private val lockTimeouts =
        Counter
            .builder(LOCK_TIMEOUTS)
            .description("Likes and unlikes refused because their post row stayed locked")
            .register(meterRegistry)

    override fun limitLockWait() = likes.limitLockWait()

    override fun add(
        postId: IdType,
        userId: IdType,
    ): Boolean = guarded { likes.insertIfAbsent(postId, userId) == 1 }

    override fun remove(
        postId: IdType,
        userId: IdType,
    ): Boolean = guarded { likes.deleteLike(postId, userId) == 1 }

    override fun countUp(postId: IdType): Boolean = guarded { likes.countUp(postId) == 1 }

    override fun countDown(postId: IdType) {
        guarded { likes.countDown(postId) }
    }

    override fun isVisible(postId: IdType): Boolean = posts.existsByPostIdAndHiddenAtIsNull(postId)

    override fun likedBy(userId: IdType): List<IdType> = likes.findPostIdsByUserId(userId)

    // Rethrown, never swallowed: PostgreSQL has aborted the transaction, which then rolls back.
    private fun <T> guarded(block: () -> T): T =
        try {
            block()
        } catch (e: CannotAcquireLockException) {
            if (sqlState(e) != LOCK_NOT_AVAILABLE) throw e
            lockTimeouts.increment()
            log.debug("like refused: the post row is locked")
            throw PostBusyException(e)
        } catch (e: DataIntegrityViolationException) {
            if (sqlState(e) != FOREIGN_KEY_VIOLATION) throw e
            throw DomainException(ErrorCode.NOT_FOUND, "Not Found", e)
        }

    private fun sqlState(e: Throwable): String? = generateSequence(e) { it.cause }.filterIsInstance<SQLException>().firstOrNull()?.sqlState

    companion object {
        /** Micrometer name; Prometheus shows it as board_like_lock_timeouts_total, as the Rust services. */
        const val LOCK_TIMEOUTS = "board.like.lock.timeouts"

        private const val LOCK_NOT_AVAILABLE = "55P03"
        private const val FOREIGN_KEY_VIOLATION = "23503"
    }
}
