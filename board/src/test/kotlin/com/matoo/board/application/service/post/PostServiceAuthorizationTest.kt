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
import kotlin.test.assertTrue

/**
 * An application service unit test with fake ports (no external infrastructure).
 * Ownership authorization is delegated to the domain (Post.assertOwnedBy/editBy), so exceptions are
 * asserted by DomainException + errorCode (external behaviour: 403/404 unchanged).
 */
class PostServiceAuthorizationTest {
    private class FakePorts(
        private val stored: Post?,
    ) : PostLoadPort,
        PostCommandPort {
        val saved = mutableListOf<Post>()
        var deletedId: IdType? = null

        override fun findById(id: IdType): Post? = stored?.takeIf { it.postId == id }

        override fun lock(id: IdType): Post? = findById(id)

        override fun lockShared(id: IdType): Post? = findById(id)

        override fun save(data: Post): Post = data.also { saved.add(it) }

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
        title = "old title",
        content = "old content",
        createdAt = Instant.now(),
    )

    private fun service(ports: FakePorts) =
        PostService(ports, ports, FakeCommentCommandPort(), FakeMemberPort(), FakeOutboxPort(), NoopTxExecutor())

    @Test
    fun `a withdrawn member cannot write or edit`() {
        val ports = FakePorts(ownedPost(ownerId = FakeMemberPort.WITHDRAWN))

        for (write in listOf<suspend () -> Unit>(
            { service(ports).create(FakeMemberPort.WITHDRAWN, "title", "content") },
            { service(ports).update("post-1", FakeMemberPort.WITHDRAWN, "x", "y") },
        )) {
            val ex = assertFailsWith<DomainException> { runBlocking { write() } }
            assertEquals(ErrorCode.FORBIDDEN, ex.errorCode)
        }
        assertTrue(ports.saved.isEmpty(), "nothing is saved for a withdrawn member")
    }

    @Test
    fun `a write or edit fails with SERVICE_UNAVAILABLE while user cannot answer`() {
        val ports = FakePorts(ownedPost(ownerId = FakeMemberPort.DOWN))

        for (write in listOf<suspend () -> Unit>(
            { service(ports).create(FakeMemberPort.DOWN, "title", "content") },
            { service(ports).update("post-1", FakeMemberPort.DOWN, "x", "y") },
        )) {
            val ex = assertFailsWith<DomainException> { runBlocking { write() } }
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, ex.errorCode)
        }
        assertTrue(ports.saved.isEmpty())
    }

    @Test
    fun `update by a non-owner throws FORBIDDEN`() {
        val ports = FakePorts(ownedPost())

        val ex =
            assertFailsWith<DomainException> {
                runBlocking { service(ports).update("post-1", userId = "attacker", title = "x", content = "y") }
            }

        assertEquals(ErrorCode.FORBIDDEN, ex.errorCode)
        assertTrue(ports.saved.isEmpty(), "no save must happen on authorization failure")
    }

    @Test
    fun `update of a missing post throws NOT_FOUND`() {
        val ports = FakePorts(stored = null)

        val ex =
            assertFailsWith<DomainException> {
                runBlocking { service(ports).update("missing", userId = "owner", title = "x", content = "y") }
            }

        assertEquals(ErrorCode.NOT_FOUND, ex.errorCode)
    }

    @Test
    fun `a withdrawn member cannot delete, nor can one who cannot be checked`() {
        for ((member, code) in listOf(
            FakeMemberPort.WITHDRAWN to ErrorCode.FORBIDDEN,
            FakeMemberPort.DOWN to ErrorCode.SERVICE_UNAVAILABLE,
        )) {
            val ports = FakePorts(ownedPost(ownerId = member))
            for (id in listOf("post-1", "missing")) {
                val ex = assertFailsWith<DomainException> { runBlocking { service(ports).delete(id, member) } }
                assertEquals(code, ex.errorCode, "$member $id")
            }
            assertNull(ports.deletedId, "nothing is deleted")
        }
    }

    @Test
    fun `delete by a non-owner throws FORBIDDEN`() {
        val ports = FakePorts(ownedPost())

        val ex =
            assertFailsWith<DomainException> {
                runBlocking { service(ports).delete("post-1", userId = "attacker") }
            }

        assertEquals(ErrorCode.FORBIDDEN, ex.errorCode)
        assertNull(ports.deletedId, "delete must not be issued on authorization failure")
    }

    @Test
    fun `delete of a missing post throws NOT_FOUND`() {
        val ports = FakePorts(stored = null)

        val ex =
            assertFailsWith<DomainException> {
                runBlocking { service(ports).delete("missing", userId = "owner") }
            }

        assertEquals(ErrorCode.NOT_FOUND, ex.errorCode)
    }

    @Test
    fun `update by the owner applies changes and saves`() {
        val ports = FakePorts(ownedPost())

        runBlocking {
            service(ports).update("post-1", userId = "owner", title = "new title", content = "new content")
        }

        val result = ports.saved.single()
        assertEquals("new title", result.title)
        assertEquals("new content", result.content)
        assertEquals("owner", result.userId)
    }
}
