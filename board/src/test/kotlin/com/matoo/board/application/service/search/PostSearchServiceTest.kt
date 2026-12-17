package com.matoo.board.application.service.search

import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.board.application.port.out.PostSearchPort
import com.matoo.board.application.port.out.SearchUnavailableException
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import com.matoo.core.support.query.Sort
import com.matoo.core.testsupport.NoopTxExecutor
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PostSearchServiceTest {
    private class Db(
        vararg posts: PostView,
    ) : PostReadPort {
        val posts = posts.associateBy { it.id }.toSortedMap()

        override fun findPost(postId: IdType): PostView? = posts[postId]

        override fun postExists(postId: IdType): Boolean = postId in posts

        override fun findComment(commentId: IdType): CommentView? = null

        override fun findPosts(
            page: PageQuery,
            createdAt: DateRange,
            sort: Sort<PostSort>,
        ): List<PostView> = posts.values.toList()

        override fun countPosts(createdAt: DateRange): Long = posts.size.toLong()

        override fun findComments(
            postId: IdType,
            page: PageQuery,
            sort: Sort<CommentSort>,
        ): List<CommentView> = emptyList()

        override fun countComments(postId: IdType): Long = 0

        override fun findPostsByIds(ids: Collection<IdType>): List<PostView> = ids.mapNotNull { posts[it] }

        override fun findPostsAfter(
            after: IdType?,
            limit: Int,
        ): List<PostView> = posts.values.filter { after == null || it.id > after }.take(limit)
    }

    private class Engine(
        var hits: List<String> = emptyList(),
    ) : PostSearchPort {
        val docs = mutableMapOf<String, PostView>()
        val removed = mutableListOf<String>()
        var down = false
        var failBackfill = false
        var aborted: String? = null
        var finished: String? = null
        var lastWindow: PageQuery? = null
        var lastRange: DateRange? = null

        private fun up() {
            if (down) throw SearchUnavailableException("down")
        }

        override suspend fun upsert(posts: List<PostView>) {
            up()
            posts.forEach { docs[it.id] = it }
        }

        override suspend fun remove(ids: List<String>) {
            up()
            removed += ids
            ids.forEach { docs.remove(it) }
        }

        override suspend fun search(
            text: SearchText,
            page: PageQuery,
            createdAt: DateRange,
        ): Pair<List<String>, Long> {
            up()
            lastWindow = page
            lastRange = createdAt
            return hits to hits.size.toLong()
        }

        override suspend fun beginRebuild(): String = "posts-2"

        override suspend fun backfill(posts: List<PostView>) {
            if (failBackfill) throw SearchUnavailableException("bulk failed")
            posts.forEach { docs.putIfAbsent(it.id, it) }
        }

        override suspend fun finishRebuild(index: String) {
            finished = index
        }

        override suspend fun abortRebuild(index: String) {
            aborted = index
        }
    }

    private fun post(id: String) =
        PostView(id = id, authorId = "u-1", authorNickname = null, title = "t $id", content = "c", createdAt = Instant.EPOCH)

    @Test
    fun `results come from the database in engine order and a gone post is skipped, not removed`() =
        runBlocking {
            val engine = Engine(hits = listOf("p-2", "gone", "p-1", "p-2"))
            val service = PostSearchService(Db(post("p-1"), post("p-2")), engine, NoopTxExecutor())
            val range = DateRange.parse("2026-01-01", null)
            val page = service.search(SearchText.parse("hello"), PageQuery.of(1, 10), range)
            assertEquals(listOf("p-2", "p-1"), page.items.map { it.id })
            assertEquals(10L, engine.lastWindow?.offset)
            assertEquals(range, engine.lastRange)
            assertEquals(emptyList(), engine.removed, "a query changes nothing")
        }

    @Test
    fun `a page past the window is 400 and an engine that is down is 503`() {
        val engine = Engine()
        val service = PostSearchService(Db(), engine, NoopTxExecutor())
        val text = SearchText.parse("x")
        runBlocking { service.search(text, PageQuery.of(49, 20), DateRange.ALL) }
        val tooDeep = assertThrows<DomainException> { runBlocking { service.search(text, PageQuery.of(50, 20), DateRange.ALL) } }
        assertEquals(ErrorCode.BAD_REQUEST, tooDeep.errorCode)
        assertEquals("only the first 1000 results can be paged", tooDeep.message)
        engine.down = true
        val e = assertThrows<DomainException> { runBlocking { service.search(text, PageQuery.of(), DateRange.ALL) } }
        assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
    }

    @Test
    fun `indexing writes a live post and removes a deleted one`() =
        runBlocking {
            val engine = Engine()
            val service = PostSearchService(Db(post("p-1")), engine, NoopTxExecutor())
            service.indexPost("p-1")
            service.indexPost("p-9")
            assertTrue("p-1" in engine.docs)
            assertEquals(listOf("p-9"), engine.removed)
        }

    @Test
    fun `a rebuild copies every post in batches and switches, a failure aborts it`() =
        runBlocking {
            val posts = (1..PostSearchService.BATCH + 3).map { post("p-%04d".format(it)) }
            val engine = Engine()
            val written = PostSearchService(Db(*posts.toTypedArray()), engine, NoopTxExecutor()).rebuild()
            assertEquals(posts.size.toLong(), written)
            assertEquals(posts.size, engine.docs.size)
            assertEquals("posts-2", engine.finished)

            val failing = Engine().apply { failBackfill = true }
            val e =
                assertThrows<DomainException> {
                    runBlocking { PostSearchService(Db(post("p-1")), failing, NoopTxExecutor()).rebuild() }
                }
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
            assertEquals("posts-2", failing.aborted)
            assertEquals(null, failing.finished)
        }
}
