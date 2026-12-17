package com.matoo.board.application.service

import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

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
            page: PageQuery,
            createdAt: DateRange,
            sort: Sort<PostSort>,
        ): List<PostView> = listOfNotNull(post).also { calls += page.limit to page.offset }

        override fun countPosts(createdAt: DateRange): Long = 41

        override fun findPostsByIds(ids: Collection<IdType>): List<PostView> = listOfNotNull(post).filter { it.id in ids }

        override fun findPostsAfter(
            after: IdType?,
            limit: Int,
        ): List<PostView> = emptyList()

        override fun findComments(
            postId: IdType,
            page: PageQuery,
            sort: Sort<CommentSort>,
        ): List<CommentView> = emptyList<CommentView>().also { calls += page.limit to page.offset }

        override fun countComments(postId: IdType): Long = 3
    }

    private val post = PostView(id = "p-1", authorId = "u-1", authorNickname = null, title = "t", content = "c", createdAt = Instant.EPOCH)

    @Test
    fun `a page carries its number, its size and the total`() =
        runBlocking {
            val reads = Reads(post)

            val page = BoardQueryService(reads, tx).listPosts(PageQuery.of(2, 0), DateRange.ALL, Sort.desc(PostSort.CREATED_AT))

            assertEquals(listOf(20 to 40L), reads.calls)
            assertEquals(2, page.page)
            assertEquals(20, page.size)
            assertEquals(41L, page.totalElements)
        }

    @Test
    fun `comments of a missing post are 404, a missing post is 404`() {
        val service = BoardQueryService(Reads(null), tx)

        assertEquals(
            ErrorCode.NOT_FOUND,
            assertThrows<DomainException> { runBlocking { service.listComments("x", PageQuery.of(), OLDEST) } }.errorCode,
        )
        assertEquals(ErrorCode.NOT_FOUND, assertThrows<DomainException> { runBlocking { service.getPost("x") } }.errorCode)
        assertEquals(ErrorCode.NOT_FOUND, assertThrows<DomainException> { runBlocking { service.getComment("x") } }.errorCode)
    }

    @Test
    fun `comments page carries the post's total`() =
        runBlocking {
            val page = BoardQueryService(Reads(post), tx).listComments("p-1", PageQuery.of(0, 5), OLDEST)

            assertEquals(5, page.size)
            assertEquals(3L, page.totalElements)
        }

    private companion object {
        val OLDEST = Sort.asc(CommentSort.CREATED_AT)
    }
}
