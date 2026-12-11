package com.matoo.board.application.service.search

import com.matoo.board.application.model.Page
import com.matoo.board.application.port.`in`.PostSearchUseCase
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.board.application.port.out.PostSearchPort
import com.matoo.board.application.port.out.SearchUnavailableException
import com.matoo.board.domain.model.Post
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Post search: the engine decides which posts match and in what order; the posts are read from the
 * database, so a stale document never shows a deleted post. The indexer reads the current state for
 * every event, so a redelivered one writes the current state.
 */
@Service
class PostSearchService(
    private val postReadPort: PostReadPort,
    private val searchPort: PostSearchPort,
    private val txExecutor: TxExecutor,
) : PostSearchUseCase {
    private val log = LoggerFactory.getLogger(javaClass)
    private val rebuilding = AtomicBoolean(false)

    override suspend fun search(
        text: String,
        page: Int,
        size: Int,
    ): Page<Post> {
        val query = text.trim()
        val chars = query.codePointCount(0, query.length)
        if (chars !in 1..MAX_QUERY_CHARS) {
            throw DomainException(ErrorCode.BAD_REQUEST, "q must be 1 to $MAX_QUERY_CHARS characters")
        }
        val limit = Page.sizeFor(0, size)
        if (page < 0 || (page.toLong() + 1) * limit > MAX_RESULT_WINDOW) {
            throw DomainException(ErrorCode.BAD_REQUEST, "only the first $MAX_RESULT_WINDOW results can be paged")
        }
        val (ids, total) = engine { searchPort.search(query, page * limit, limit) }
        val found = txExecutor.readTx { postReadPort.findPostsByIds(ids) }.associateBy { it.postId }
        val items = ids.distinct().mapNotNull { found[it] }
        val gone = ids.filterNot { it in found }
        if (gone.isNotEmpty()) {
            // A document the indexer has not removed yet: removed now, best effort.
            runCatching { searchPort.remove(gone) }
                .onFailure { log.warn("removing stale search documents failed: {}", it.message) }
        }
        return Page(items = items, page = page, size = limit, totalElements = total)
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
            after = posts.last().postId
            searchPort.backfill(posts)
            val ids = posts.map { it.postId }
            val alive = txExecutor.readTx { postReadPort.findPostsByIds(ids) }.map { it.postId }.toSet()
            searchPort.remove(ids.filterNot { it in alive })
            written += posts.size
        }
    }

    private suspend fun <T> engine(block: suspend () -> T): T =
        try {
            block()
        } catch (e: SearchUnavailableException) {
            log.warn("search unavailable: {}", e.message)
            throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "search is unavailable", e)
        }

    companion object {
        /** Longest search text, in characters. */
        const val MAX_QUERY_CHARS = 100

        /** Deepest result that can be paged to; deeper pages cost the engine more. */
        const val MAX_RESULT_WINDOW = 1_000L

        /** Posts read from the database per batch when the index is rebuilt. */
        const val BATCH = 500
    }
}
