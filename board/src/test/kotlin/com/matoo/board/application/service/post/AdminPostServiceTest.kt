package com.matoo.board.application.service.post

import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostQueryPort
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.testsupport.FakeOutboxPort
import com.matoo.core.testsupport.NoopTxExecutor
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AdminPostServiceTest {
    private class Store(
        val posts: MutableMap<IdType, Post>,
    ) : PostQueryPort,
        PostCommandPort {
        val removedComments = mutableListOf<IdType>()
        val comments =
            object : CommentCommandPort {
                override fun save(data: Comment): Comment = data

                override fun deleteById(id: IdType) {}

                override fun deleteByPostId(id: IdType) {
                    removedComments.add(id)
                }
            }

        override fun findById(id: IdType): Post? = posts[id]

        override fun save(data: Post): Post = data

        override fun deleteById(id: IdType): Boolean = posts.remove(id) != null
    }

    private val post = Post(postId = "p-1", userId = "author", title = "t", content = "c", createdAt = Instant.now())

    @Test
    fun `removes any post with its comments and returns it`() =
        runBlocking {
            val store = Store(mutableMapOf(post.postId to post))
            val removed = AdminPostService(store, store, store.comments, FakeOutboxPort(), NoopTxExecutor()).remove("p-1")
            assertEquals("author", removed.userId)
            assertTrue(store.posts.isEmpty())
            assertEquals(listOf("p-1"), store.removedComments)
        }

    @Test
    fun `a missing post is not found`() {
        val store = Store(mutableMapOf())
        val e =
            assertFailsWith<DomainException> {
                runBlocking {
                    AdminPostService(
                        store,
                        store,
                        store.comments,
                        FakeOutboxPort(),
                        NoopTxExecutor(),
                    ).remove("p-1")
                }
            }
        assertEquals(ErrorCode.NOT_FOUND, e.errorCode)
        assertTrue(store.removedComments.isEmpty())
    }

    @Test
    fun `a post removed concurrently is not found`() {
        val store =
            object : PostQueryPort by Store(mutableMapOf(post.postId to post)), PostCommandPort by Store(mutableMapOf()) {}
        val comments = Store(mutableMapOf())
        val e =
            assertFailsWith<DomainException> {
                runBlocking { AdminPostService(store, store, comments.comments, FakeOutboxPort(), NoopTxExecutor()).remove("p-1") }
            }
        assertEquals(ErrorCode.NOT_FOUND, e.errorCode)
        assertTrue(comments.removedComments.isEmpty())
    }
}
