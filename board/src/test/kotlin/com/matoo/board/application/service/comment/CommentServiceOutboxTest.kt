package com.matoo.board.application.service.comment

import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.CommentLoadPort
import com.matoo.board.application.port.out.PostLoadPort
import com.matoo.board.contracts.CommentCreatedEvent
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.core.constant.IdType
import com.matoo.core.event.EventSerde
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.FakeOutboxPort
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** CommentService writes the comment and its event in one transaction (Transactional Outbox). */
class CommentServiceOutboxTest {
    private class FlagTx : TxExecutor {
        var inside = false

        override suspend fun <T> tx(block: () -> T): T {
            inside = true
            try {
                return block()
            } finally {
                inside = false
            }
        }

        override suspend fun <T> readTx(block: () -> T): T = block()
    }

    private class Comments :
        CommentCommandPort,
        CommentLoadPort {
        val saved = mutableListOf<Comment>()

        override fun save(data: Comment): Comment = data.also { saved += it }

        override fun findById(id: IdType): Comment? = saved.find { it.commentId == id }

        override fun deleteById(id: IdType): Boolean = saved.removeIf { it.commentId == id }

        override fun deleteByPostId(id: IdType) = Unit
    }

    private fun posts(post: Post?) =
        object : PostLoadPort {
            override fun findById(id: IdType): Post? = post

            override fun lock(id: IdType): Post? = post

            override fun lockShared(id: IdType): Post? = post
        }

    @Test
    fun `the comment and an ids-only event are written in the same transaction`() =
        runBlocking {
            val tx = FlagTx()
            val outbox = FakeOutboxPort { tx.inside }
            val post = Post(postId = "p-1", userId = "author-1", title = "Post title", content = "Body")
            val comments = Comments()
            val service = CommentService(comments, comments, posts(post), outbox, FakeMemberPort(), tx)

            val saved = service.addComment(postId = "p-1", userId = "commenter-1", content = "New comment")

            assertTrue(outbox.appendedInsideTx)
            val row = outbox.events.single()
            assertEquals("board.comment.created", row.eventType)
            val envelope = EventSerde.deserializeEnvelope(row.body, CommentCreatedEvent::class.java)
            assertEquals(row.id, envelope.eventId)
            assertEquals(CommentCreatedEvent("p-1", saved, "author-1", "commenter-1"), envelope.payload)
            assertTrue("Post title" !in row.body && "New comment" !in row.body)
        }

    @Test
    fun `a withdrawn member writes neither the comment nor an event`() =
        runBlocking {
            val comments = Comments()
            val outbox = FakeOutboxPort()
            val post = Post(postId = "p-1", userId = "author-1", title = "Post title", content = "Body")
            val service = CommentService(comments, comments, posts(post), outbox, FakeMemberPort(), FlagTx())

            val ex = assertThrows<DomainException> { service.addComment("p-1", FakeMemberPort.WITHDRAWN, "c") }

            assertEquals(ErrorCode.FORBIDDEN, ex.errorCode)
            assertTrue(comments.saved.isEmpty() && outbox.events.isEmpty())
        }

    @Test
    fun `no comment is written while user cannot answer`() =
        runBlocking {
            val comments = Comments()
            val outbox = FakeOutboxPort()
            val post = Post(postId = "p-1", userId = "author-1", title = "Post title", content = "Body")
            val service = CommentService(comments, comments, posts(post), outbox, FakeMemberPort(), FlagTx())

            val ex = assertThrows<DomainException> { service.addComment("p-1", FakeMemberPort.DOWN, "c") }

            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, ex.errorCode)
            assertTrue(comments.saved.isEmpty() && outbox.events.isEmpty())
        }

    @Test
    fun `a missing post writes neither the comment nor an event`() =
        runBlocking {
            val comments = Comments()
            val outbox = FakeOutboxPort()
            val service = CommentService(comments, comments, posts(null), outbox, FakeMemberPort(), FlagTx())

            assertThrows<DomainException> { service.addComment("p-x", "u", "c") }

            assertTrue(comments.saved.isEmpty() && outbox.events.isEmpty())
        }

    @Test
    fun `only its author deletes a comment, on its own visible post`() =
        runBlocking {
            val comments = Comments()
            val post = Post(postId = "p-1", userId = "author-1", title = "Post title", content = "Body")

            fun service(post: Post?) = CommentService(comments, comments, posts(post), FakeOutboxPort(), FakeMemberPort(), FlagTx())
            val id = service(post).addComment("p-1", "kim", "c")

            for ((call, code) in listOf<Pair<suspend () -> Unit, ErrorCode>>(
                suspend { service(post).deleteComment("p-1", id, "author-1") } to ErrorCode.FORBIDDEN,
                suspend { service(post).deleteComment("p-2", id, "kim") } to ErrorCode.NOT_FOUND,
                suspend { service(post).deleteComment("p-1", "none", "kim") } to ErrorCode.NOT_FOUND,
                suspend { service(null).deleteComment("p-1", id, "kim") } to ErrorCode.NOT_FOUND,
                suspend { service(null).deleteComment("p-1", "none", FakeMemberPort.WITHDRAWN) } to ErrorCode.FORBIDDEN,
                suspend { service(null).deleteComment("p-1", "none", FakeMemberPort.DOWN) } to ErrorCode.SERVICE_UNAVAILABLE,
            )) {
                assertEquals(code, assertThrows<DomainException> { call() }.errorCode)
            }
            assertEquals(1, comments.saved.size)
            service(post).deleteComment("p-1", id, "kim")
            assertTrue(comments.saved.isEmpty())
        }
}
