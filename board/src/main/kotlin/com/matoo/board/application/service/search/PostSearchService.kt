package com.matoo.board.application.service.search

import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.`in`.PostIndexUseCase
import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.board.application.port.out.PostSearchPort
import com.matoo.board.application.port.out.SearchUnavailableException
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.ServiceUnavailableException
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import com.matoo.core.support.transaction.TxExecutor
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Post search: the engine decides which posts match and in what order; the posts are read from the
 * database, so a stale document never shows a deleted or hidden post. The indexer reads the current state for
 * every event, so a redelivered one writes the current state.
 */
@Service
class PostSearchService(
    private val postReadPort: PostReadPort,
    private val searchPort: PostSearchPort,
    private val txExecutor: TxExecutor,
) : PostSearchUseCase,
    PostIndexUseCase {
    private val log = LoggerFactory.getLogger(javaClass)
    private val rebuilding = AtomicBoolean(false)

    override suspend fun search(
        text: SearchText,
        page: PageQuery,
        createdAt: DateRange,
    ): Page<PostView> {
        if (page.offset + page.limit > MAX_RESULT_WINDOW) {
            throw DomainException(ErrorCode.BAD_REQUEST, "only the first $MAX_RESULT_WINDOW results can be paged")
        }
        val (ids, total) = engine { searchPort.search(text, page, createdAt) }
        val found = txExecutor.readTx { postReadPort.findPostsByIds(ids) }.associateBy { it.id }
        // A document of a deleted or hidden post is skipped here; the indexer removes it.
        val items = ids.distinct().mapNotNull { found[it] }
        return Page(items, page, total)
    }

    override suspend fun indexPost(postId: String) {
        val post = txExecutor.readTx { postReadPort.findPost(postId) }
        if (post == null) searchPort.remove(listOf(postId)) else searchPort.upsert(listOf(post))
    }

    /**
     * One rebuild at a time per process (409 otherwise). It runs to its end even when the caller goes
     * away, so a dropped HTTP call cannot leave writes on a half-built index.
     */
    override suspend fun rebuild(): Long {
        if (!rebuilding.compareAndSet(false, true)) throw DomainException(ErrorCode.CONFLICT, "a rebuild is already running")
        try {
            return withContext(NonCancellable) { engine { rebuildOnce() } }
        } finally {
            rebuilding.set(false)
        }
    }

    private suspend fun rebuildOnce(): Long {
        val index = searchPort.beginRebuild()
        val result =
            runCatching {
                val written = backfill()
                searchPort.finishRebuild(index)
                written
            }
        result.exceptionOrNull()?.let {
            runCatching { searchPort.abortRebuild(index) }.onFailure { e ->
                log.error("rebuild failed and writes still go to {}: run reindex-search again ({})", index, e.message)
            }
        }
        return result.getOrThrow()
    }

    /** Copies every post into the index being rebuilt; a post deleted while its batch was copied is removed again. */
    private suspend fun backfill(): Long {
        var after: String? = null
        var written = 0L
        while (true) {
            val posts = txExecutor.readTx { postReadPort.findPostsAfter(after, BATCH) }
            if (posts.isEmpty()) return written
            after = posts.last().id
            searchPort.backfill(posts)
            val ids = posts.map { it.id }
            val alive = txExecutor.readTx { postReadPort.findPostsByIds(ids) }.map { it.id }.toSet()
            searchPort.remove(ids.filterNot { it in alive })
            written += posts.size
        }
    }

    /** A refusal of the open circuit is 503 with Retry-After and a debug line: the breaker logged the outage once. */
    private suspend fun <T> engine(block: suspend () -> T): T =
        try {
            block()
        } catch (e: SearchUnavailableException) {
            val wait = e.retryAfter
            if (wait != null) {
                log.debug("search unavailable: {}", e.message)
                throw ServiceUnavailableException(wait.toSecondsCeil(), UNAVAILABLE, e)
            }
            log.warn("search unavailable: {}", e.message)
            throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, UNAVAILABLE, e)
        }

    companion object {
        private const val UNAVAILABLE = "search is unavailable"

        /** Whole seconds, rounded up, at least 1. */
        private fun Duration.toSecondsCeil(): Long = maxOf(plusNanos(NANOS_PER_SECOND - 1).seconds, 1)

        private const val NANOS_PER_SECOND = 1_000_000_000L

        /** Deepest result that can be paged to; deeper pages cost the engine more. */
        const val MAX_RESULT_WINDOW = 1_000L

        /** Posts read from the database per batch when the index is rebuilt. */
        const val BATCH = 500
    }
}
