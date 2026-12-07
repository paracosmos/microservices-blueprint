package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.adapter.out.persistence.comment.CommentEntity
import com.matoo.board.infrastructure.config.QueryDslConfig
import com.matoo.core.support.query.DateRange
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.hibernate.SessionFactory
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals

@DataJpaTest(properties = ["spring.jpa.properties.hibernate.generate_statistics=true"])
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import(QueryDslConfig::class, PostQueryDslAdapter::class)
class PostQueryDslAdapterTest {
    @Autowired
    lateinit var adapter: PostQueryDslAdapter

    @Autowired
    lateinit var em: EntityManager

    @Autowired
    lateinit var emf: EntityManagerFactory

    @BeforeEach
    fun seed() {
        createPost("p-before", "2026-09-16T14:59:59.999Z", comments = 1)
        createPost("p-from", "2026-09-16T15:00:00Z", comments = 2)
        createPost("p-to-last", "2026-09-18T14:59:59.999Z", comments = 3)
        createPost("p-after", "2026-09-18T15:00:00Z", comments = 0)
        em.flush()
        em.clear()
    }

    @Test
    fun `range keeps from day start and the whole to day, excludes neighbours`() {
        val range = DateRange(LocalDate.of(2026, 9, 17), LocalDate.of(2026, 9, 18))

        val ids = adapter.findSummaries(limit = 10, offset = 0, createdAt = range).map { it.postId }

        assertEquals(listOf("p-to-last", "p-from"), ids)
    }

    @Test
    fun `open-ended ranges apply only the given bound`() {
        val fromOnly = adapter.findSummaries(10, 0, DateRange(LocalDate.of(2026, 9, 17), null)).map { it.postId }
        val toOnly = adapter.findSummaries(10, 0, DateRange(null, LocalDate.of(2026, 9, 16))).map { it.postId }

        assertEquals(listOf("p-after", "p-to-last", "p-from"), fromOnly)
        assertEquals(listOf("p-before"), toOnly)
    }

    @Test
    fun `list with comment counts runs as a single statement regardless of row count`() {
        val stats = emf.unwrap(SessionFactory::class.java).statistics
        stats.clear()

        val summaries = adapter.findSummaries(10, 0, null)

        assertEquals(listOf(0L, 3L, 2L, 1L), summaries.map { it.commentCount })
        assertEquals(1, stats.prepareStatementCount)
    }

    private fun createPost(
        postId: String,
        createdAt: String,
        comments: Int,
    ) {
        em.persist(PostEntity(postId = postId, userId = "u-1", title = postId, content = "c", createdAt = null))
        repeat(comments) { i ->
            em.persist(CommentEntity(commentId = "$postId-c$i", postId = postId, userId = "u-1", content = "c", createdAt = null))
        }
        em.flush()
        em
            .createNativeQuery("update post set created_at = :at where post_id = :id")
            .setParameter("at", Instant.parse(createdAt))
            .setParameter("id", postId)
            .executeUpdate()
    }
}
