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
 * Post 삭제 정합성 회귀 테스트: softDeleteByPostId 는 대상 postId 의 미삭제 댓글을 모두
 * soft-delete 하고, 타 post 댓글은 보존하며, 멱등해야 한다(재삭제 시 영향 행 0).
 *
 * PostService.delete 가 단일 트랜잭션 블록에서 postCommandPort.deleteById(Post soft-delete)와
 * commentCommandPort.deleteByPostId(이 쿼리)를 함께 호출해 동일 postId 댓글을 정리한다.
 * 여기서는 그 정리 쿼리(softDeleteByPostId)를 리포지토리 레벨에서 검증한다.
 *
 * DB 설정은 공용 `test` 프로파일(application-test.yml)을 재사용한다(H2 PostgreSQL 모드, Flyway off).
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

        // post-1 의 두 댓글이 모두 갱신되어야 한다.
        assertEquals(2, affected)
        assertNull(commentRepository.findByIdOrNull("c1"), "post-1 comment must be soft-deleted")
        assertNull(commentRepository.findByIdOrNull("c2"), "post-1 comment must be soft-deleted")
        // 타 post 댓글은 보존.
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
