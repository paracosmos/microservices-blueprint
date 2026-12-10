package com.matoo.board.adapter.out.persistence.comment

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.data.repository.findByIdOrNull
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Post delete consistency regression test: softDeleteByPostId must soft-delete every live comment of the
 * target postId, keep other posts' comments, and be idempotent (0 rows affected on a second delete).
 *
 * PostService.delete calls postCommandPort.deleteById (post soft-delete) and
 * commentCommandPort.deleteByPostId (this query) in one transaction block to clean up the same postId's comments.
 * This test checks that cleanup query (softDeleteByPostId) at the repository level.
 *
 * The database setup reuses the shared `test` profile (application-test.yml; H2 PostgreSQL mode, Flyway off).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class CommentJpaRepositoryCascadeDeleteTest {
    @Autowired
    lateinit var commentRepository: CommentJpaRepository

    private fun newComment(
        commentId: String,
        postId: String,
    ) = CommentEntity(
        commentId = commentId,
        postId = postId,
        userId = "user-1",
        content = "content",
        createdAt = null,
    )

    @Test
    fun `softDeleteByPostId removes every comment of the target post and preserves other posts`() {
        commentRepository.save(newComment("c1", "post-1"))
        commentRepository.save(newComment("c2", "post-1"))
        commentRepository.save(newComment("c3", "post-2"))

        val affected = commentRepository.softDeleteByPostId("post-1")

        // Both comments of post-1 must be updated.
        assertEquals(2, affected)
        assertNull(commentRepository.findByIdOrNull("c1"), "post-1 comment must be soft-deleted")
        assertNull(commentRepository.findByIdOrNull("c2"), "post-1 comment must be soft-deleted")
        // Other posts' comments are kept.
        assertNotNull(commentRepository.findByIdOrNull("c3"), "post-2 comment must remain")
    }

    @Test
    fun `softDeleteByPostId is idempotent - second call affects no rows`() {
        commentRepository.save(newComment("c1", "post-1"))
        commentRepository.save(newComment("c2", "post-1"))

        assertEquals(2, commentRepository.softDeleteByPostId("post-1"))
        assertEquals(0, commentRepository.softDeleteByPostId("post-1"))
    }

    @Test
    fun `softDeleteByPostId affects no rows for a post with no comments`() {
        commentRepository.save(newComment("c1", "post-1"))

        assertEquals(0, commentRepository.softDeleteByPostId("post-unknown"))
        assertNotNull(commentRepository.findByIdOrNull("c1"))
    }
}
