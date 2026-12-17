package com.matoo.board.application.service.post

import com.matoo.board.adapter.out.persistence.post.PostEntity
import com.matoo.board.adapter.out.persistence.post.PostJpaRepository
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.domain.model.Comment
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.core.constant.IdType
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.data.repository.findByIdOrNull
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

/**
 * End-to-end atomicity (no partial commit) check: PostService.delete built from the real SpringTxExecutor, the real PostRepositoryAdapter
 * and a stub CommentCommandPort that throws in the cascade step (deleteByPostId).
 * When the cascade fails, the tx helper must roll back so the post soft-delete is undone too,
 * which proves that SpringTxExecutor.tx really drives commit and rollback.
 *
 * The database reuses the shared `test` profile (application-test.yml; H2 PostgreSQL mode, Flyway off,
 * ddl-auto create-drop).
 */
@SpringBootTest
@ActiveProfiles("test")
class PostDeleteAtomicityTest {
    class CascadeBoomException : RuntimeException("comment cascade failed")

    @TestConfiguration
    class StubConfig {
        // Replace the CommentCommandPort injected into PostService (@Primary) with a stub that fails the cascade.
        @Bean
        @Primary
        fun throwingCommentCommandPort(): CommentCommandPort =
            object : CommentCommandPort {
                override fun save(data: Comment): Comment = data

                override fun deleteById(id: IdType): Boolean = true

                override fun deleteByPostId(id: IdType): Unit = throw CascadeBoomException()
            }

        // The member check asks Redis, which this test does not need.
        @Bean
        @Primary
        fun memberPort(): MemberPort = FakeMemberPort()
    }

    @Autowired
    lateinit var postService: PostService

    @Autowired
    lateinit var postJpaRepository: PostJpaRepository

    @Test
    fun `delete rolls back the post soft-delete when the comment cascade fails`() {
        val postId = "atomic-post-1"
        val ownerId = "owner-1"
        postJpaRepository.save(
            PostEntity(
                postId = postId,
                userId = ownerId,
                title = "t",
                content = "c",
                createdAt = null,
            ),
        )

        assertFailsWith<CascadeBoomException> {
            runBlocking { postService.delete(postId, ownerId) }
        }

        // The cascade failure rolls back the whole tx, so the post must still be live.
        // Under @SQLRestriction(deleted_at IS NULL), a non-null lookup means the soft-delete was rolled back.
        assertNotNull(
            postJpaRepository.findByIdOrNull(postId),
            "post soft-delete must be rolled back when the comment cascade fails",
        )
    }
}
