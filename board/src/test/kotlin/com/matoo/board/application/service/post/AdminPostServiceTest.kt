package com.matoo.board.application.service.post

import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostLoadPort
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.board.testsupport.FakeMemberPort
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
    ) : PostLoadPort,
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
    fun `removes any post with its comments and returns its author`() =
        runBlocking {
            val store = Store(mutableMapOf(post.postId to post))
            val authorId =
                AdminPostService(
                    store,
                    store,
                    store.comments,
                    FakeMemberPort(),
                    FakeOutboxPort(),
                    NoopTxExecutor(),
                ).remove("p-1", "admin")
            assertEquals("author", authorId)
            assertTrue(store.posts.isEmpty())
            assertEquals(listOf("p-1"), store.removedComments)
        }

    @Test
    fun `a withdrawn admin removes nothing, nor does one who cannot be checked`() {
        val store = Store(mutableMapOf(post.postId to post))
        val outbox = FakeOutboxPort()
        val service = AdminPostService(store, store, store.comments, FakeMemberPort(), outbox, NoopTxExecutor())

        for ((admin, code) in listOf(
            FakeMemberPort.WITHDRAWN to ErrorCode.FORBIDDEN,
            FakeMemberPort.DOWN to ErrorCode.SERVICE_UNAVAILABLE,
        )) {
            for (id in listOf("p-1", "missing")) {
                val e = assertFailsWith<DomainException> { runBlocking { service.remove(id, admin) } }
                assertEquals(code, e.errorCode, "$admin $id")
            }
        }
        assertEquals(setOf("p-1"), store.posts.keys)
        assertTrue(store.removedComments.isEmpty())
        assertTrue(outbox.events.isEmpty())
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
                        FakeMemberPort(),
                        FakeOutboxPort(),
                        NoopTxExecutor(),
                    ).remove("p-1", "admin")
                }
            }
        assertEquals(ErrorCode.NOT_FOUND, e.errorCode)
        assertTrue(store.removedComments.isEmpty())
    }

    @Test
    fun `a post removed concurrently is not found`() {
        val store =
            object : PostLoadPort by Store(mutableMapOf(post.postId to post)), PostCommandPort by Store(mutableMapOf()) {}
        val comments = Store(mutableMapOf())
        val e =
            assertFailsWith<DomainException> {
                runBlocking {
                    AdminPostService(store, store, comments.comments, FakeMemberPort(), FakeOutboxPort(), NoopTxExecutor())
                        .remove("p-1", "admin")
                }
            }
        assertEquals(ErrorCode.NOT_FOUND, e.errorCode)
        assertTrue(comments.removedComments.isEmpty())
    }
}
