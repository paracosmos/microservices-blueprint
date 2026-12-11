package com.matoo.board.application.service

import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.transaction.TxExecutor
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** Paging rules: size 0 means 20, size <= 100, page <= 1000. */
class BoardQueryServiceTest {
    private val tx =
        object : TxExecutor {
            override suspend fun <T> tx(block: () -> T): T = block()

            override suspend fun <T> readTx(block: () -> T): T = block()
        }

    private class Reads(
        private val post: PostView?,
    ) : PostReadPort {
        val calls = mutableListOf<Pair<Int, Long>>()

        override fun findPost(postId: IdType): PostView? = post

        override fun postExists(postId: IdType): Boolean = post != null

        override fun findComment(commentId: IdType): CommentView? = null

        override fun findPosts(
            limit: Int,
            offset: Long,
            createdAt: DateRange?,
        ): List<PostView> = listOfNotNull(post).also { calls += limit to offset }

        override fun countPosts(createdAt: DateRange?): Long = 41

        override fun findPostsByIds(ids: Collection<IdType>): List<PostView> = listOfNotNull(post).filter { it.id in ids }

        override fun findPostsAfter(
            after: IdType?,
            limit: Int,
        ): List<PostView> = emptyList()

        override fun findComments(
            postId: IdType,
            limit: Int,
            offset: Long,
        ): List<CommentView> = emptyList<CommentView>().also { calls += limit to offset }

        override fun countComments(postId: IdType): Long = 3
    }

    private val post = PostView(id = "p-1", authorId = "u-1", authorNickname = null, title = "t", content = "c", createdAt = Instant.EPOCH)

    @Test
    fun `size 0 means 20 and the offset is page times size`() =
        runBlocking {
            val reads = Reads(post)

            val page = BoardQueryService(reads, tx).listPosts(page = 2, size = 0, createdAt = null)

            assertEquals(listOf(20 to 40L), reads.calls)
            assertEquals(20, page.size)
            assertEquals(41L, page.totalElements)
        }

    @Test
    fun `size over 100 or page over 1000 is 400`() {
        val service = BoardQueryService(Reads(post), tx)
        listOf(0 to 101, 1_001 to 10, -1 to 10, 0 to -1).forEach { (page, size) ->
            val e = assertThrows<DomainException> { runBlocking { service.listPosts(page, size, null) } }
            assertEquals(ErrorCode.BAD_REQUEST, e.errorCode)
        }
    }

    @Test
    fun `the largest size and page are accepted`() =
        runBlocking {
            val reads = Reads(post)

            BoardQueryService(reads, tx).listPosts(page = 1_000, size = 100, createdAt = null)

            assertEquals(listOf(100 to 100_000L), reads.calls)
        }

    @Test
    fun `comments of a missing post are 404, a missing post is 404`() {
        val service = BoardQueryService(Reads(null), tx)

        assertEquals(ErrorCode.NOT_FOUND, assertThrows<DomainException> { runBlocking { service.listComments("x", 0, 0) } }.errorCode)
        assertEquals(ErrorCode.NOT_FOUND, assertThrows<DomainException> { runBlocking { service.getPost("x") } }.errorCode)
        assertEquals(ErrorCode.NOT_FOUND, assertThrows<DomainException> { runBlocking { service.getComment("x") } }.errorCode)
    }

    @Test
    fun `comments page carries the post's total`() =
        runBlocking {
            val page = BoardQueryService(Reads(post), tx).listComments("p-1", page = 0, size = 5)

            assertEquals(5, page.size)
            assertEquals(3L, page.totalElements)
        }
}
