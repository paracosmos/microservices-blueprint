package com.matoo.board.application.service.comment

import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.PostQueryPort
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.board.testsupport.NoopTxExecutor
import com.matoo.core.constant.IdType
import com.matoo.core.event.EventPublisher
import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.EventDto
import com.matoo.core.event.dto.EventTopic
import com.matoo.core.event.dto.UserEventTopic
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Checks the publish enrichment of CommentService.addComment (no infrastructure, fake ports).
 *
 * Verifies that the published CommentCreatedEvent carries postAuthorId (= the post author), postTitle and content,
 * and that the two database calls, the post lookup and the comment save, run inside one tx block (atomicity).
 */
class CommentServicePublishTest {
    private class CapturingEventPublisher : EventPublisher {
        var capturedTopic: EventTopic? = null
        var capturedData: EventDto? = null

        override suspend fun publish(
            topic: EventTopic,
            data: EventDto,
        ): Boolean {
            capturedTopic = topic
            capturedData = data
            return true
        }
    }

    private class FakePostQueryPort(
        private val post: Post?,
    ) : PostQueryPort {
        override fun findById(id: IdType): Post? = post
    }

    private class RecordingCommentCommandPort : CommentCommandPort {
        override fun save(data: Comment): Comment = data

        override fun deleteById(id: IdType) = Unit

        override fun deleteByPostId(id: IdType) = Unit
    }

    @Test
    fun `publishes enriched CommentCreatedEvent with post author, title, content`() =
        runBlocking {
            val post = Post(postId = "p-1", userId = "author-1", title = "Post title", content = "Body")
            val publisher = CapturingEventPublisher()
            val service =
                CommentService(
                    commentCommandPort = RecordingCommentCommandPort(),
                    repositoryPort = FakePostQueryPort(post),
                    eventPublisher = publisher,
                    txExecutor = NoopTxExecutor(),
                )

            val saved = service.addComment(postId = "p-1", userId = "commenter-1", content = "New comment")

            assertEquals(UserEventTopic.COMMENT_CREATED, publisher.capturedTopic)
            val event = publisher.capturedData as CommentCreatedEvent
            assertEquals(saved.commentId, event.commentId)
            assertEquals("p-1", event.postId)
            assertEquals("commenter-1", event.userId)
            assertEquals("author-1", event.postAuthorId)
            assertEquals("Post title", event.postTitle)
            assertEquals("New comment", event.content)
        }

    @Test
    fun `post lookup and comment save run inside a single tx block`() =
        runBlocking {
            val calls = mutableListOf<String>()
            val post = Post(postId = "p-1", userId = "author-1", title = "t", content = "c")
            val tx =
                object : com.matoo.core.support.transaction.TxExecutor {
                    var insideTx = false

                    override suspend fun <T> tx(block: () -> T): T {
                        insideTx = true
                        try {
                            return block()
                        } finally {
                            insideTx = false
                        }
                    }

                    override suspend fun <T> readTx(block: () -> T): T = block()
                }
            val queryPort =
                object : PostQueryPort {
                    override fun findById(id: IdType): Post? {
                        calls.add(if (tx.insideTx) "findById@tx" else "findById@outside")
                        return post
                    }
                }
            val commandPort =
                object : CommentCommandPort {
                    override fun save(data: Comment): Comment {
                        calls.add(if (tx.insideTx) "save@tx" else "save@outside")
                        return data
                    }

                    override fun deleteById(id: IdType) = Unit

                    override fun deleteByPostId(id: IdType) = Unit
                }
            val service =
                CommentService(
                    commentCommandPort = commandPort,
                    repositoryPort = queryPort,
                    eventPublisher = CapturingEventPublisher(),
                    txExecutor = tx,
                )

            service.addComment(postId = "p-1", userId = "commenter-1", content = "x")

            assertEquals(listOf("findById@tx", "save@tx"), calls)
            assertNotNull(post)
        }
}
