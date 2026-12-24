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
        var listed: Pair<DateRange, Sort<PostSort>>? = null
        var counted: DateRange? = null

        override fun findPost(postId: IdType): PostView? = post

        override fun postExists(postId: IdType): Boolean = post != null

        override fun findComment(commentId: IdType): CommentView? = null

        override fun findPosts(
            page: PageQuery,
            createdAt: DateRange,
            sort: Sort<PostSort>,
        ): List<PostView> =
            listOfNotNull(post).also {
                calls += page.limit to page.offset
                listed = createdAt to sort
            }

        override fun countPosts(createdAt: DateRange): Long = 41L.also { counted = createdAt }

        override fun findPostsByIds(ids: Collection<IdType>): List<PostView> = listOfNotNull(post).filter { it.id in ids }

        var likedAsked: Collection<IdType>? = null

        // Liked posts are those whose id starts with p.
        override fun findLikedPostIds(
            userId: IdType,
            postIds: Collection<IdType>,
        ): List<IdType> = postIds.filter { it.startsWith("p") }.reversed().also { likedAsked = postIds.toList() }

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

    private val post =
        PostView(
            id = "p-1",
            authorId = "u-1",
            authorNickname = null,
            authorAvatarUrl = null,
            title = "t",
            content = "c",
            createdAt = Instant.EPOCH,
            likeCount = 0,
        )

    @Test
    fun `a page carries its number, its size and the total of the same range`() =
        runBlocking {
            val reads = Reads(post)
            val range = DateRange.parse("2026-01-01", null)
            val sort = Sort.asc(PostSort.CREATED_AT)

            val page = BoardQueryService(reads, tx).listPosts(PageQuery.of(2, 0), range, sort)

            assertEquals(listOf(20 to 40L), reads.calls)
            assertEquals(range to sort, reads.listed)
            assertEquals(range, reads.counted, "the total counts the same days")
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

    @Test
    fun `liked posts keep the asked order, each once, and the query is bounded`() =
        runBlocking {
            val reads = Reads(post)
            val service = BoardQueryService(reads, tx)

            assertEquals(listOf("p2", "p1"), service.likedPosts("u", listOf("p2", "x", "", "p1", "p2")))
            assertEquals(listOf("p2", "x", "p1"), reads.likedAsked, "duplicates and empty ids are not asked")
            for (empty in listOf(emptyList(), listOf(""), listOf("", ""))) {
                val refused = assertThrows<DomainException> { runBlocking { service.likedPosts("u", empty) } }
                assertEquals(ErrorCode.BAD_REQUEST, refused.errorCode, empty.toString())
            }
            val fifty = (1..50).map { "p$it" }
            assertEquals(50, service.likedPosts("u", fifty + fifty).size, "50 different ids, each twice")
            val refused = assertThrows<DomainException> { runBlocking { service.likedPosts("u", fifty + "p51") } }
            assertEquals(ErrorCode.BAD_REQUEST to "postIds may name at most 50 posts", refused.errorCode to refused.message)
        }

    private companion object {
        val OLDEST = Sort.asc(CommentSort.CREATED_AT)
    }
}
