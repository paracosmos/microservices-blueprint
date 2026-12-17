package com.matoo.board.application.service.post

import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostLoadPort
import com.matoo.board.contracts.BoardEventTopic
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.core.constant.IdType
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.FakeOutboxPort
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every post change queues an ids-only post event in the same transaction, for the search index. */
class PostServiceEventsTest {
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

    private class Posts(
        var stored: Post?,
    ) : PostLoadPort,
        PostCommandPort {
        override fun findById(id: IdType): Post? = stored?.takeIf { it.postId == id }

        override fun lock(id: IdType): Post? = findById(id)

        override fun lockShared(id: IdType): Post? = findById(id)

        override fun save(data: Post): Post = data.also { stored = it }

        override fun deleteById(id: IdType): Boolean = (stored?.postId == id).also { if (it) stored = null }
    }

    private val comments =
        object : CommentCommandPort {
            override fun save(data: Comment): Comment = data

            override fun deleteById(id: IdType): Boolean = true

            override fun deleteByPostId(id: IdType) = Unit
        }

    @Test
    fun `create, update and delete each queue a post event inside the transaction`() =
        runBlocking {
            val tx = FlagTx()
            val outbox = FakeOutboxPort { tx.inside }
            val posts = Posts(null)
            val service = PostService(posts, posts, comments, FakeMemberPort(), outbox, tx)

            val created = service.create("owner", "title", "content")
            service.update(created, "owner", "new title", "new content")
            service.delete(created, "owner")

            assertEquals(List(3) { BoardEventTopic.POST_CHANGED.value }, outbox.events.map { it.eventType })
            assertTrue(outbox.events.all { it.body.contains(created) })
            assertTrue(outbox.appendedInsideTx)
        }

    @Test
    fun `a delete that removed nothing queues no event`() =
        runBlocking {
            val outbox = FakeOutboxPort()
            val post = Post(postId = "p-1", userId = "owner", title = "t", content = "c", createdAt = Instant.now())
            val posts =
                object : PostLoadPort by Posts(post), PostCommandPort by Posts(null) {}
            PostService(posts, posts, comments, FakeMemberPort(), outbox, FlagTx()).delete("p-1", "owner")
            assertTrue(outbox.events.isEmpty())
        }
}
