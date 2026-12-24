package com.matoo.board

import com.matoo.board.adapter.out.persistence.like.PostLikePersistenceAdapter
import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.port.out.AuthorProfilePort
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostLikePort
import com.matoo.board.application.port.out.PostLoadPort
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.board.application.service.AuthorService
import com.matoo.board.application.service.post.PostLikeService
import com.matoo.board.application.service.post.PostService
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.board.testsupport.FakePostReportPort
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.ServiceUnavailableException
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.PostgresTest
import com.matoo.user.contracts.MemberStatus
import io.micrometer.core.instrument.MeterRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Likes and their counts on the migrated PostgreSQL schema. */
@PostgresTest
class PostLikeTest {
    @Autowired
    lateinit var port: PostLikePort

    @Autowired
    lateinit var reads: PostReadPort

    @Autowired
    lateinit var profiles: AuthorProfilePort

    @Autowired
    @Qualifier("postRepositoryAdapter")
    lateinit var commands: PostCommandPort

    @Autowired
    @Qualifier("postRepositoryAdapter")
    lateinit var loads: PostLoadPort

    @Autowired
    lateinit var comments: CommentCommandPort

    @Autowired
    lateinit var outbox: OutboxPort

    @Autowired
    lateinit var meters: MeterRegistry

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val likes get() = PostLikeService(port, FakeMemberPort(), tx)

    @BeforeEach
    fun posts() {
        for (table in listOf("post_likes", "post_reports", "posts", "outbox_events", "member_profiles")) jdbc.execute("delete from $table")
        for (id in listOf("p1", "p2", "hidden", "deleted")) {
            jdbc.update(
                "insert into posts (id, author_id, title, content, created_at, updated_at) " +
                    "values (?, 'kim', 't', 'c', now(), timestamptz '2026-12-01 00:00:00Z')",
                id,
            )
        }
    }

    private fun count(id: String) = jdbc.queryForObject("select like_count from posts where id = ?", Long::class.java, id)

    private fun rows() = jdbc.queryForObject("select count(*) from post_likes", Int::class.java)

    private fun hide(
        id: String,
        column: String,
    ) = jdbc.update("update posts set $column = now() where id = ?", id)

    private suspend fun refused(call: suspend () -> Unit) = assertFailsWith<DomainException> { call() }.errorCode

    @Test
    fun `likes are counted once and only on visible posts, without a post change`() =
        runBlocking {
            likes.like("p1", "u1")
            likes.like("p1", "u1")
            likes.like("p1", "u2")
            assertEquals(2L, count("p1"))
            likes.unlike("p1", "u2")
            likes.unlike("p1", "u2")
            likes.unlike("p1", "u3")
            assertEquals(1L, count("p1"))
            assertEquals(0, jdbc.queryForObject("select count(*) from outbox_events", Int::class.java), "no event")
            assertEquals(
                0,
                jdbc.queryForObject("select count(*) from posts where updated_at <> timestamptz '2026-12-01 00:00:00Z'", Int::class.java),
                "no new updatedAt",
            )

            // A like of a post hidden since can still be taken back, and the count follows.
            likes.like("hidden", "u1")
            hide("hidden", "hidden_at")
            hide("deleted", "deleted_at")
            assertEquals(ErrorCode.NOT_FOUND, refused { likes.like("hidden", "u2") })
            likes.unlike("hidden", "u1")
            assertEquals(ErrorCode.NOT_FOUND, refused { likes.unlike("hidden", "u1") })
            assertEquals(0L, count("hidden"))
            assertEquals(ErrorCode.NOT_FOUND, refused { likes.like("deleted", "u1") })
            assertEquals(0L, count("deleted"))
            // No such post: the foreign key ends in not found.
            assertEquals(ErrorCode.NOT_FOUND, refused { likes.like("missing", "u1") })
            assertEquals(ErrorCode.NOT_FOUND, refused { likes.unlike("missing", "u1") })
            assertEquals(1, rows(), "only u1's like of p1 is left")
        }

    @Test
    fun `the query side reads likes of visible posts, and counts with the posts`() =
        runBlocking {
            for (id in listOf("p1", "p2", "hidden")) likes.like(id, "u1")
            likes.like("p1", "u2")
            hide("hidden", "hidden_at")

            val liked = tx.readTx { reads.findLikedPostIds("u1", listOf("p1", "hidden", "deleted", "missing")) }
            assertEquals(listOf("p1"), liked)
            assertEquals(
                mapOf("p1" to 2L, "p2" to 1L),
                tx.readTx { reads.findPostsByIds(listOf("p1", "p2")) }.associate {
                    it.id to
                        it.likeCount
                },
            )
            assertEquals(2L, tx.readTx { reads.findPost("p1") }?.likeCount)
        }

    @Test
    fun `an edit keeps the count`() =
        runBlocking {
            likes.like("p1", "u1")
            PostService(commands, loads, comments, FakeMemberPort(), outbox, tx).update("p1", "kim", "new", "new")
            assertEquals(1L, count("p1"))
            assertEquals("new", jdbc.queryForObject("select title from posts where id = 'p1'", String::class.java))
        }

    @Test
    fun `a purged member loses every like once, a withdrawn one keeps them`() =
        runBlocking {
            val authors = AuthorService(profiles, port, FakePostReportPort(), tx)
            for (id in listOf("p1", "p2")) likes.like(id, "gone")
            likes.like("p1", "stays")
            likes.like("p2", "away")
            hide("p2", "hidden_at")

            authors.apply(AuthorSnapshot("away", "lee", null, MemberStatus.WITHDRAWN, 2))
            authors.apply(AuthorSnapshot("gone", null, null, MemberStatus.DELETED, 3))
            authors.apply(AuthorSnapshot("gone", null, null, MemberStatus.DELETED, 3))

            assertEquals(1L to 1L, count("p1") to count("p2"))
            assertEquals(2, rows())
        }

    @Test
    fun `concurrent likes are all counted`() =
        runBlocking {
            val members = (0 until 10).map { "u$it" } + List(5) { "same" }
            members.map { async(Dispatchers.IO) { likes.like("p1", it) } }.awaitAll()
            assertEquals(11L, count("p1"))
            assertEquals(11, rows())
        }

    @Test
    fun `a locked post answers busy and is counted`() =
        runBlocking {
            val timeouts = { meters.find(PostLikePersistenceAdapter.LOCK_TIMEOUTS).counter()?.count() ?: 0.0 }
            likes.like("p1", "u2")
            val before = timeouts()
            val held = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val holder =
                async(Dispatchers.IO) {
                    tx.tx {
                        jdbc.queryForList("select id from posts where id = 'p1' for update")
                        held.complete(Unit)
                        check(release.await(WAIT_SECONDS, TimeUnit.SECONDS))
                    }
                }
            held.await()

            for (call in listOf<suspend () -> Unit>({ likes.like("p1", "u1") }, { likes.unlike("p1", "u2") })) {
                val started = System.nanoTime()
                val refused = assertFailsWith<ServiceUnavailableException> { call() }
                assertEquals(1L, refused.retryAfterSecs)
                assertTrue(Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(WAIT_SECONDS))
            }
            release.countDown()
            holder.await()

            assertEquals(before + 2, timeouts())
            assertEquals(1L, count("p1"), "neither call changed anything")
            assertEquals(1, rows())
        }

    private companion object {
        const val WAIT_SECONDS = 5L
    }
}
