package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.adapter.out.persistence.comment.CommentEntity
import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.PostSort
import com.matoo.board.infrastructure.config.QueryDslConfig
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.query.SortDirection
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
        val range = DateRange.parse("2026-09-17", "2026-09-18")

        val ids = adapter.findPosts(PageQuery.of(), range, NEWEST).map { it.id }

        assertEquals(listOf("p-to-last", "p-from"), ids)
    }

    @Test
    fun `open-ended ranges apply only the given bound`() {
        val fromOnly = adapter.findPosts(PageQuery.of(), DateRange.parse("2026-09-17", null), NEWEST).map { it.id }
        val toOnly = adapter.findPosts(PageQuery.of(), DateRange.parse(null, "2026-09-16"), NEWEST).map { it.id }

        assertEquals(listOf("p-after", "p-to-last", "p-from"), fromOnly)
        assertEquals(listOf("p-before"), toOnly)
    }

    @Test
    fun `count follows the same range as the rows`() {
        val range = DateRange.parse("2026-09-17", "2026-09-18")

        assertEquals(2L, adapter.countPosts(range))
        assertEquals(4L, adapter.countPosts(DateRange.ALL))
    }

    @Test
    fun `comments are oldest first, paged, and counted per post`() {
        val page = adapter.findComments("p-to-last", PageQuery.of(1, 2), OLDEST).map { it.id }

        assertEquals(listOf("p-to-last-c2"), page)
        assertEquals(3L, adapter.countComments("p-to-last"))
        assertEquals(0L, adapter.countComments("p-after"))
    }

    @Test
    fun `rows of the same instant page without repeats in both directions`() {
        em.createNativeQuery("update posts set created_at = timestamp '2026-09-17 00:00:00'").executeUpdate()
        em.createNativeQuery("update comments set created_at = timestamp '2026-09-17 00:00:00'").executeUpdate()
        val posts = listOf("p-after", "p-before", "p-from", "p-to-last")
        val comments = listOf("p-to-last-c0", "p-to-last-c1", "p-to-last-c2")

        for (direction in SortDirection.entries) {
            val seenPosts =
                posts.indices.flatMap { adapter.findPosts(PageQuery.of(it, 1), DateRange.ALL, Sort(PostSort.CREATED_AT, direction)) }
            val seenComments =
                comments.indices.flatMap { adapter.findComments("p-to-last", PageQuery.of(it, 1), Sort(CommentSort.CREATED_AT, direction)) }

            assertEquals(if (direction == SortDirection.ASC) posts else posts.reversed(), seenPosts.map { it.id })
            assertEquals(if (direction == SortDirection.ASC) comments else comments.reversed(), seenComments.map { it.id })
        }
    }

    @Test
    fun `lists follow the creation time, not the id`() {
        val oldest = adapter.findPosts(PageQuery.of(0, 1), DateRange.ALL, Sort.asc(PostSort.CREATED_AT)).map { it.id }

        assertEquals(listOf("p-before"), oldest)

        // The comment with the last id is the oldest.
        em.createNativeQuery("update comments set created_at = timestamp '2026-09-17 00:00:00' where id = 'p-to-last-c2'").executeUpdate()
        val first = adapter.findComments("p-to-last", PageQuery.of(0, 1), OLDEST).map { it.id }
        val last = adapter.findComments("p-to-last", PageQuery.of(2, 1), Sort.desc(CommentSort.CREATED_AT)).map { it.id }
        assertEquals(listOf("p-to-last-c2"), first)
        assertEquals(listOf("p-to-last-c2"), last)
    }

    @Test
    fun `a post page is one statement and a missing post is null`() {
        val stats = emf.unwrap(SessionFactory::class.java).statistics
        stats.clear()

        adapter.findPosts(PageQuery.of(), DateRange.ALL, NEWEST)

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

        val page = adapter.findPosts(PageQuery.of(), DateRange.ALL, NEWEST).associate { it.id to it.authorNickname }

        assertEquals(1, stats.prepareStatementCount)
        assertEquals("kim", page["p-from"])
        assertNull(page["p-w"], "withdrawn author")
        stats.clear()
        val comments = adapter.findComments("p-from", PageQuery.of(), OLDEST).associate { it.id to it.authorNickname }
        assertEquals(1, stats.prepareStatementCount)
        assertEquals("kim", comments["p-from-c0"])
        assertNull(comments["c-n"], "not in the copy yet")
        stats.clear()
        assertEquals("kim", adapter.findComment("p-from-c0")?.authorNickname)
        assertEquals(1, stats.prepareStatementCount, "the post check is part of the statement")
        assertEquals("https://photos.test/kim", adapter.findComment("p-from-c0")?.authorAvatarUrl)
        assertEquals("https://photos.test/kim", adapter.findPost("p-from")?.authorAvatarUrl)
        assertNull(adapter.findPost("p-w")?.authorAvatarUrl, "withdrawn author")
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
                "insert into member_profiles (user_id, nickname, avatar_url, status, version, updated_at) " +
                    "values (:u, :n, :a, :s, 1, now())",
            ).setParameter("u", userId)
            .setParameter("n", nickname)
            .setParameter("a", "https://photos.test/$nickname")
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

    private companion object {
        val NEWEST = Sort.desc(PostSort.CREATED_AT)
        val OLDEST = Sort.asc(CommentSort.CREATED_AT)
    }
}
