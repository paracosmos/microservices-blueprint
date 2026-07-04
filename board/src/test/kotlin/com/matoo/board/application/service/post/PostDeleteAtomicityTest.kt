package com.matoo.board.application.service.post

import com.matoo.board.adapter.out.persistence.post.PostEntity
import com.matoo.board.adapter.out.persistence.post.PostJpaRepository
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.domain.model.Comment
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
 * 원자성(부분 커밋 없음) end-to-end 검증: 실제 SpringTxExecutor + 실제 PostRepositoryAdapter +
 * cascade 단계(deleteByPostId)에서 예외를 던지는 스텁 CommentCommandPort 로 PostService.delete 를 구성한다.
 * cascade 가 실패하면 tx 헬퍼가 롤백을 구동해 post soft-delete 도 되돌려져야 한다 —
 * 즉 SpringTxExecutor.tx 가 커밋/롤백을 실제로 구동함을 증명한다.
 *
 * DB 는 공용 `test` 프로파일(application-test.yml, H2 PostgreSQL 모드, Flyway/Eureka off,
 * ddl-auto create-drop)을 재사용한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class PostDeleteAtomicityTest {
    class CascadeBoomException : RuntimeException("comment cascade failed")

    @TestConfiguration
    class StubConfig {
        // @Primary 로 PostService 에 주입되는 CommentCommandPort 를 cascade 실패 스텁으로 교체한다.
        @Bean
        @Primary
        fun throwingCommentCommandPort(): CommentCommandPort =
            object : CommentCommandPort {
                override fun save(data: Comment): Comment = data

                override fun deleteById(id: IdType) {}

                override fun deleteByPostId(id: IdType): Unit = throw CascadeBoomException()
            }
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

        // cascade 실패로 tx 전체가 롤백되어 post 는 여전히 미삭제 상태여야 한다.
        // @SQLRestriction(deleted_at IS NULL) 하에서 조회가 non-null 이면 soft-delete 가 롤백된 것이다.
        assertNotNull(
            postJpaRepository.findByIdOrNull(postId),
            "post soft-delete must be rolled back when the comment cascade fails",
        )
    }
}
