package com.matoo.board.application.port.out

import com.matoo.board.application.model.PostView
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import java.time.Duration

/**
 * The search engine. Writes go to the index searches read from, except during a rebuild, when they
 * go to the new index. Any failure is an [SearchUnavailableException].
 */
interface PostSearchPort {
    /** Adds or replaces documents. */
    suspend fun upsert(posts: List<PostView>)

    /** Removes documents; a missing one is not an error. */
    suspend fun remove(ids: List<String>)

    /** Ids of the posts created within [createdAt] that match [text] in title and content, best match first, and how many match. */
    suspend fun search(
        text: SearchText,
        page: PageQuery,
        createdAt: DateRange,
    ): Pair<List<String>, Long>

    /** Creates a new index and sends writes there. Returns its name. */
    suspend fun beginRebuild(): String

    /** Adds documents to the new index unless a write already put them there. */
    suspend fun backfill(posts: List<PostView>)

    /** Sends searches to [index] and deletes the older indexes. */
    suspend fun finishRebuild(index: String)

    /** Gives up a rebuild: writes go back to the index searches read, and [index] is deleted. */
    suspend fun abortRebuild(index: String)
}

/**
 * The search engine is off or did not answer; [failure]: a timeout, a connection error, a 5xx or a 429.
 * [retryAfter] is set only when the circuit refused the call: how long it keeps refusing.
 */
class SearchUnavailableException(
    message: String,
    val failure: Boolean,
    cause: Throwable? = null,
    val retryAfter: Duration? = null,
) : RuntimeException(message, cause)
