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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        createPost("p-before", "2026-09-16T23:59:59.999Z", comments = 1)
        createPost("p-from", "2026-09-17T00:00:00Z", comments = 2)
        createPost("p-to-last", "2026-09-18T23:59:59.999Z", comments = 3)
        createPost("p-after", "2026-09-19T00:00:00Z", comments = 0)
        em.flush()
        em.clear()
    }

    @Test
    fun `range keeps the UTC from day start and the whole UTC to day, excludes neighbours`() {
        val range = DateRange(LocalDate.of(2026, 9, 17), LocalDate.of(2026, 9, 18))

        val ids = adapter.findPosts(limit = 10, offset = 0, createdAt = range).map { it.id }

        assertEquals(listOf("p-to-last", "p-from"), ids)
    }

    @Test
    fun `open-ended ranges apply only the given bound`() {
        val fromOnly = adapter.findPosts(10, 0, DateRange(LocalDate.of(2026, 9, 17), null)).map { it.id }
        val toOnly = adapter.findPosts(10, 0, DateRange(null, LocalDate.of(2026, 9, 16))).map { it.id }

        assertEquals(listOf("p-after", "p-to-last", "p-from"), fromOnly)
        assertEquals(listOf("p-before"), toOnly)
    }

    @Test
    fun `count follows the same range as the rows`() {
        val range = DateRange(LocalDate.of(2026, 9, 17), LocalDate.of(2026, 9, 18))

        assertEquals(2L, adapter.countPosts(range))
        assertEquals(4L, adapter.countPosts(null))
    }

    @Test
    fun `comments are oldest first, paged, and counted per post`() {
        val page = adapter.findComments("p-to-last", limit = 2, offset = 1).map { it.id }

        assertEquals(listOf("p-to-last-c1", "p-to-last-c2"), page)
        assertEquals(3L, adapter.countComments("p-to-last"))
        assertEquals(0L, adapter.countComments("p-after"))
    }

    @Test
    fun `a post page is one statement and a missing post is null`() {
        val stats = emf.unwrap(SessionFactory::class.java).statistics
        stats.clear()

        adapter.findPosts(10, 0, null)

        assertEquals(1, stats.prepareStatementCount)
        assertNull(adapter.findPost("nope"))
        assertEquals("p-from", adapter.findPost("p-from")?.id)
    }

    @Test
    fun `views carry the nickname of active authors only, in the same statement`() {
        profile("u-1", "kim", "active")
        em.persist(PostEntity(postId = "p-w", userId = "u-w", title = "t", content = "c", createdAt = Instant.now()))
        em.persist(CommentEntity(commentId = "c-n", postId = "p-from", userId = "u-new", content = "c", createdAt = Instant.now()))
        profile("u-w", "lee", "withdrawn")
        em.flush()
        val stats = emf.unwrap(SessionFactory::class.java).statistics
        stats.clear()

        val page = adapter.findPosts(10, 0, null).associate { it.id to it.authorNickname }

        assertEquals(1, stats.prepareStatementCount)
        assertEquals("kim", page["p-from"])
        assertNull(page["p-w"], "withdrawn author")
        stats.clear()
        val comments = adapter.findComments("p-from", 10, 0).associate { it.id to it.authorNickname }
        assertEquals(1, stats.prepareStatementCount)
        assertEquals("kim", comments["p-from-c0"])
        assertNull(comments["c-n"], "not in the copy yet")
        stats.clear()
        assertEquals("kim", adapter.findComment("p-from-c0")?.authorNickname)
        assertEquals(1, stats.prepareStatementCount, "the post check is part of the statement")
        assertNull(adapter.findComment("c-n")?.authorNickname, "not in the copy yet")
    }

    @Test
    fun `a deleted post hides its comments and no longer exists`() {
        assertTrue(adapter.postExists("p-from"))
        assertEquals("p-from-c0", adapter.findComment("p-from-c0")?.id)

        em.createNativeQuery("update posts set deleted_at = now() where id = 'p-from'").executeUpdate()

        assertFalse(adapter.postExists("p-from"))
        assertNull(adapter.findComment("p-from-c0"))
        assertNull(adapter.findComment("nope"))
    }

    @Test
    fun `search reads skip deleted posts and page by id`() {
        em.createNativeQuery("update posts set deleted_at = now() where id = 'p-from'").executeUpdate()

        val found = adapter.findPostsByIds(listOf("p-after", "p-from", "nope")).map { it.id }
        val first = adapter.findPostsAfter(null, 2).map { it.id }
        val next = adapter.findPostsAfter(first.last(), 2).map { it.id }

        assertEquals(listOf("p-after"), found)
        assertEquals(listOf("p-after", "p-before"), first)
        assertEquals(listOf("p-to-last"), next)
        assertEquals(emptyList(), adapter.findPostsByIds(emptyList()))
    }

    private fun profile(
        userId: String,
        nickname: String,
        status: String,
    ) {
        em
            .createNativeQuery(
                "insert into member_profiles (user_id, nickname, status, version, updated_at) values (:u, :n, :s, 1, now())",
            ).setParameter("u", userId)
            .setParameter("n", nickname)
            .setParameter("s", status)
            .executeUpdate()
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
            .createNativeQuery("update posts set created_at = :at where id = :id")
            .setParameter("at", Instant.parse(createdAt))
            .setParameter("id", postId)
            .executeUpdate()
    }
}
