package com.matoo.board.application.service.post

import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostQueryPort
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.board.testsupport.NoopTxExecutor
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * cascade 삭제가 어댑터에서 서비스 작업 단위로 이전됐음을 검증하는 단위 테스트.
 * PostService.delete 는 단일 tx 블록에서 postCommandPort.deleteById 와
 * commentCommandPort.deleteByPostId 를 함께 호출해야 하고(오케스트레이션),
 * 인가 실패(비소유자) 시에는 둘 다 호출되지 않아야 한다.
 */
class PostServiceCascadeDeleteTest {
    private class FakePostPorts(
        private val stored: Post?,
    ) : PostQueryPort,
        PostCommandPort {
        var deletedId: IdType? = null

        override fun findById(id: IdType): Post? = stored?.takeIf { it.postId == id }

        override fun save(data: Post): Post = data

        override fun deleteById(id: IdType) {
            deletedId = id
        }
    }

    private class FakeCommentCommandPort : CommentCommandPort {
        var deletedByPostId: IdType? = null

        override fun save(data: Comment): Comment = data

        override fun deleteById(id: IdType) {}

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
    ) = PostService(post, post, comment, NoopTxExecutor())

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
