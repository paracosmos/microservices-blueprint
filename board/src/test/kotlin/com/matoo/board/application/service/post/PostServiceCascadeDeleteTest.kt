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
import kotlin.test.assertNull

/**
 * Unit test checking that the cascade delete moved from the adapter to the service unit of work.
 * PostService.delete must call postCommandPort.deleteById and
 * commentCommandPort.deleteByPostId together in one tx block (orchestration),
 * and neither may be called when authorization fails (not the owner).
 */
class PostServiceCascadeDeleteTest {
    private class FakePostPorts(
        private val stored: Post?,
    ) : PostLoadPort,
        PostCommandPort {
        var deletedId: IdType? = null

        override fun findById(id: IdType): Post? = stored?.takeIf { it.postId == id }

        override fun lock(id: IdType): Post? = findById(id)

        override fun lockShared(id: IdType): Post? = findById(id)

        override fun save(data: Post): Post = data

        override fun deleteById(id: IdType): Boolean {
            deletedId = id
            return true
        }
    }

    private class FakeCommentCommandPort : CommentCommandPort {
        var deletedByPostId: IdType? = null

        override fun save(data: Comment): Comment = data

        override fun deleteById(id: IdType): Boolean = true

        override fun deleteByPostId(id: IdType) {
            deletedByPostId = id
        }
    }

    private fun ownedPost(
        postId: String = "post-1",
        ownerId: String = "owner",
    ) = Post(
        postId = postId,
        userId = ownerId,
        title = "title",
        content = "content",
        createdAt = Instant.now(),
    )

    private fun service(
        post: FakePostPorts,
        comment: FakeCommentCommandPort,
    ) = PostService(post, post, comment, FakeMemberPort(), FakeOutboxPort(), NoopTxExecutor())

    @Test
    fun `delete by the owner soft-deletes the post and cascades to its comments`() {
        val postPorts = FakePostPorts(ownedPost())
        val commentPort = FakeCommentCommandPort()

        runBlocking { service(postPorts, commentPort).delete("post-1", userId = "owner") }

        assertEquals("post-1", postPorts.deletedId, "post must be deleted")
        assertEquals("post-1", commentPort.deletedByPostId, "comments must be cascaded")
    }

    @Test
    fun `delete by a non-owner cascades nothing`() {
        val postPorts = FakePostPorts(ownedPost())
        val commentPort = FakeCommentCommandPort()

        val ex =
            assertFailsWith<DomainException> {
                runBlocking { service(postPorts, commentPort).delete("post-1", userId = "attacker") }
            }

        assertEquals(ErrorCode.FORBIDDEN, ex.errorCode)
        assertNull(postPorts.deletedId, "post delete must not be issued on authorization failure")
        assertNull(commentPort.deletedByPostId, "comment cascade must not be issued on authorization failure")
    }
}
