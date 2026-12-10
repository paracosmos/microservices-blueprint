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
 * Regression test: CommentJpaRepository.softDeleteById must filter by commentId (the PK).
 *
 * In an earlier bug the query was `where c.postId = :id`, so passing a commentId
 * matched no row and comment deletion did nothing (0 rows affected). This test
 * prevents that regression.
 *
 * The database setup reuses the shared `test` profile (application-test.yml).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class CommentJpaRepositorySoftDeleteTest {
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
    fun `softDeleteById removes exactly the target comment and leaves siblings on the same post`() {
        val postId = "post-1"
        val target = commentRepository.save(newComment("comment-1", postId))
        val sibling = commentRepository.save(newComment("comment-2", postId))

        val affected = commentRepository.softDeleteById(target.commentId)

        // Exactly the one target row must be updated (0 rows in the earlier bug).
        assertEquals(1, affected)
        // With @SQLRestriction("deleted_at IS NULL"), a soft-deleted comment is not found.
        assertNull(commentRepository.findByIdOrNull(target.commentId), "target comment should be soft-deleted")
        // Other comments on the same post must not be affected.
        assertNotNull(commentRepository.findByIdOrNull(sibling.commentId), "sibling comment must remain")
    }

    @Test
    fun `softDeleteById does not affect comments of other posts`() {
        val target = commentRepository.save(newComment("comment-a", "post-A"))
        val other = commentRepository.save(newComment("comment-b", "post-B"))

        commentRepository.softDeleteById(target.commentId)

        assertNull(commentRepository.findByIdOrNull(target.commentId))
        assertNotNull(commentRepository.findByIdOrNull(other.commentId))
    }

    @Test
    fun `softDeleteById is idempotent - second call affects no rows`() {
        val target = commentRepository.save(newComment("comment-x", "post-X"))

        assertEquals(1, commentRepository.softDeleteById(target.commentId))
        assertEquals(0, commentRepository.softDeleteById(target.commentId))
    }
}
