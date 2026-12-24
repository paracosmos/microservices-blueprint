package com.matoo.board

import com.matoo.board.adapter.out.persistence.post.PostJpaRepository
import com.matoo.board.application.model.PostFilter
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostStatus
import com.matoo.board.application.port.out.AdminPostPort
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.CommentLoadPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostLoadPort
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.board.application.port.out.PostReportPort
import com.matoo.board.application.service.ContentAuditService
import com.matoo.board.application.service.comment.CommentService
import com.matoo.board.application.service.post.AdminPostService
import com.matoo.board.application.service.post.PostService
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.audit.Reason
import com.matoo.core.event.outbox.OutboxPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.PostgresTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What administrators do to posts, on the migrated PostgreSQL schema. */
@PostgresTest
class AdminPostTest {
    @Autowired
    lateinit var port: AdminPostPort

    @Autowired
    @Qualifier("postRepositoryAdapter")
    lateinit var commands: PostCommandPort

    @Autowired
    @Qualifier("postRepositoryAdapter")
    lateinit var loads: PostLoadPort

    @Autowired
    lateinit var reads: PostReadPort

    @Autowired
    lateinit var comments: CommentCommandPort

    @Autowired
    lateinit var commentLoads: CommentLoadPort

    @Autowired
    lateinit var reports: PostReportPort

    @Autowired
    lateinit var repository: PostJpaRepository

    @Autowired
    lateinit var outbox: OutboxPort

    @Autowired
    lateinit var audit: AuditPort

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val reason = Reason.parse("spam")
    private val newest = Sort.desc(PostSort.CREATED_AT)

    @BeforeEach
    fun posts() {
        for (table in listOf("post_likes", "post_reports", "posts", "comments", "outbox_events", "member_profiles")) {
            jdbc.execute("delete from $table")
        }
        // Not a DELETE, which the table refuses.
        jdbc.execute("truncate admin_audit_log")
        for ((i, id) in listOf("p1", "p2", "p3").withIndex()) {
            jdbc.update(
                "insert into posts (id, author_id, title, content, created_at) values (?, ?, ?, 'text', ?::timestamptz)",
                id,
                if (id == "p3") "lee" else "kim",
                "Title 100% $id",
                "2026-12-0${i + 1}T00:00:00Z",
            )
            jdbc.update("insert into comments (id, post_id, author_id, body, created_at) values (?, ?, 'lee', 'hi', now())", "c-$id", id)
        }
        jdbc.update(
            "insert into member_profiles (user_id, nickname, status, version, updated_at) values ('kim', 'Kim', 'active', 1, now())",
        )
        jdbc.update(
            "insert into member_profiles (user_id, nickname, status, version, updated_at) values ('lee', 'Lee', 'withdrawn', 1, now())",
        )
    }

    private fun admin(audit: AuditPort = this.audit) =
        AdminPostService(port, commands, comments, reports, FakeMemberPort(), outbox, audit, tx)

    private val author get() = PostService(commands, loads, comments, FakeMemberPort(), outbox, tx)

    private val commenter get() = CommentService(comments, commentLoads, loads, outbox, FakeMemberPort(), tx)

    private suspend fun entries(id: String) =
        ContentAuditService(audit, FakeMemberPort(), tx)
            .list("root", AuditFilter(targetId = id), PageQuery.of())
            .items
            .map { it.action to it.detail }

    private fun events() = jdbc.queryForObject("select count(*) from outbox_events", Int::class.java)

    private suspend fun refused(call: suspend () -> Unit) = assertFailsWith<DomainException> { call() }.errorCode

    @Test
    fun `posts are listed by state, author, title and day`() =
        runBlocking {
            jdbc.update("update posts set hidden_at = now() where id in ('p1', 'p2')")
            jdbc.update("update posts set deleted_at = now() where id = 'p1'")

            suspend fun ids(
                filter: PostFilter,
                sort: Sort<PostSort> = newest,
                page: PageQuery = PageQuery.of(),
            ) = admin().search("root", filter, page, sort).items.map { it.id }
            assertEquals(listOf("p3", "p2", "p1"), ids(PostFilter()))
            assertEquals(listOf("p1", "p2", "p3"), ids(PostFilter(), Sort.asc(PostSort.CREATED_AT)))
            assertEquals(listOf("p1"), ids(PostFilter(), page = PageQuery.of(1, 2)))
            assertEquals(listOf("p3"), ids(PostFilter(status = PostStatus.VISIBLE)))
            assertEquals(listOf("p2"), ids(PostFilter(status = PostStatus.HIDDEN)))
            assertEquals(listOf("p1"), ids(PostFilter(status = PostStatus.DELETED)))
            assertEquals(listOf("p2", "p1"), ids(PostFilter(authorId = "kim")))
            assertEquals(listOf("p3"), ids(PostFilter(title = SearchText.parse("100% P3"))))
            assertEquals(emptyList(), ids(PostFilter(title = SearchText.parse("100_"))))
            assertEquals(listOf("p2"), ids(PostFilter(period = DateRange.parse("2026-12-02", "2026-12-02"))))

            val all = admin().search("root", PostFilter(), PageQuery.of(0, 2), newest)
            assertEquals(3L to listOf(null, "Kim"), all.totalElements to all.items.map { it.authorNickname })
            val deleted = admin().get("root", "p1")
            assertEquals("text", deleted.content)
            assertNotNull(deleted.summary.deletedAt)
            assertEquals(ErrorCode.NOT_FOUND, refused { admin().get("root", "none") })
        }

    @Test
    fun `a hidden post is missing for everyone else until it is shown again`() =
        runBlocking {
            admin().hide("root", "p1", reason)
            admin().hide("root", "p1", reason)
            assertEquals(1, events(), "hiding twice changes nothing")

            tx.readTx {
                assertNull(reads.findPost("p1"))
                assertTrue(!reads.postExists("p1"))
                assertNull(reads.findComment("c-p1"))
                assertNull(loads.findById("p1"))
                assertEquals(listOf("p3", "p2"), reads.findPosts(PageQuery.of(), DateRange.ALL, newest).map { it.id })
                assertEquals(2, reads.countPosts(DateRange.ALL))
                assertEquals(listOf("p2"), reads.findPostsByIds(listOf("p1", "p2")).map { it.id }, "a stale search document")
                assertEquals(listOf("p2", "p3"), reads.findPostsAfter(null, 10).map { it.id })
            }
            assertEquals(ErrorCode.NOT_FOUND, refused { author.update("p1", "kim", "new", "new") })
            assertEquals(ErrorCode.NOT_FOUND, refused { author.delete("p1", "kim") })

            admin().unhide("root", "p1", reason)
            admin().unhide("root", "p1", reason)
            assertNotNull(tx.readTx { reads.findPost("p1") })
            assertEquals(2, events())
            val detail = mapOf("reason" to "spam")
            assertEquals(listOf("post.unhide" to detail, "post.hide" to detail).toSet(), entries("p1").toSet())
            assertEquals(2, entries("p1").size)
        }

    @Test
    fun `an edit records what changed and keeps the author and the hidden state`() =
        runBlocking {
            admin().hide("root", "p1", reason)
            admin().edit("root", "p1", "Title 100% p1", " text ")
            assertEquals(1, events(), "the same text changes nothing")
            admin().edit("root", "p1", " new ", "text")
            admin().edit("root", "p1", "new", "new text")
            assertEquals(3, events())
            val post = admin().get("root", "p1")
            assertEquals(listOf("new", "new text", "kim"), listOf(post.summary.title, post.content, post.summary.authorId))
            assertEquals(PostStatus.HIDDEN, statusOf("p1"))
            val edits = entries("p1").filter { it.first == "post.edit" }.map { it.second }
            assertEquals(
                setOf(
                    mapOf("authorId" to "kim", "changed" to listOf("title")),
                    mapOf("authorId" to "kim", "changed" to listOf("content")),
                ),
                edits.toSet(),
            )
            for ((title, content) in listOf(" " to "text", "t".repeat(201) to "text", "title" to "")) {
                assertEquals(ErrorCode.BAD_REQUEST, refused { admin().edit("root", "p1", title, content) })
            }
            admin().remove("root", "p1")
            for (id in listOf("p1", "none")) {
                assertEquals(ErrorCode.NOT_FOUND, refused { admin().edit("root", id, "x", "y") })
            }
        }

    @Test
    fun `a removal takes the comments along, also from a hidden post`() =
        runBlocking {
            admin().hide("root", "p1", reason)
            admin().remove("root", "p1")
            assertEquals(
                0,
                jdbc.queryForObject("select count(*) from comments where post_id = 'p1' and deleted_at is null", Int::class.java),
            )
            assertTrue("post.delete" to mapOf("authorId" to "kim") in entries("p1"))
            for (change in listOf<suspend () -> Unit>(
                { admin().remove("root", "p1") },
                { admin().hide("root", "p1", reason) },
                { admin().unhide("root", "p1", reason) },
                { admin().dismissReports("root", "p1", reason) },
                { admin().remove("root", "none") },
            )) {
                assertEquals(ErrorCode.NOT_FOUND, refused(change))
            }
            assertEquals(2, entries("p1").size)
        }

    @Test
    fun `a change without its audit entry is not kept`() =
        runBlocking {
            val broken =
                object : AuditPort by audit {
                    override fun append(entry: AuditEntry): Unit = error("audit down")
                }
            for (change in listOf<suspend () -> Unit>(
                { admin(broken).hide("root", "p1", reason) },
                { admin(broken).remove("root", "p1") },
                { admin(broken).edit("root", "p1", "new", "new") },
            )) {
                assertFailsWith<IllegalStateException> { change() }
            }
            assertEquals("Title 100% p1", tx.readTx { reads.findPost("p1") }?.title)
            assertEquals(0, events())
        }

    @Test
    fun `saving a stale entity keeps the post hidden`() =
        runBlocking {
            val stale = repository.findById("p1").orElseThrow()
            admin().hide("root", "p1", reason)
            stale.title = "stale"
            tx.tx { repository.save(stale) }
            assertEquals(PostStatus.HIDDEN, statusOf("p1"))
        }

    private suspend fun statusOf(id: String): PostStatus =
        admin().get("root", id).summary.let {
            when {
                it.deletedAt != null -> PostStatus.DELETED
                it.hiddenAt != null -> PostStatus.HIDDEN
                else -> PostStatus.VISIBLE
            }
        }

    @Test
    fun `a member's change waits for an administrator's and then finds no post`() =
        runBlocking {
            for ((id, sql) in mapOf("p1" to "hidden_at", "p2" to "deleted_at")) {
                for (change in listOf<suspend () -> Unit>(
                    { author.update(id, "kim", "new", "new") },
                    { author.delete(id, "kim") },
                    {
                        commenter.addComment(id, "lee", "late")
                        Unit
                    },
                )) {
                    jdbc.update("update posts set hidden_at = null, deleted_at = null where id = ?", id)
                    val held = CompletableDeferred<Unit>()
                    val release = CountDownLatch(1)
                    val moderation =
                        async(Dispatchers.IO) {
                            tx.tx {
                                jdbc.update("update posts set $sql = now() where id = ?", id)
                                held.complete(Unit)
                                check(release.await(WAIT_SECONDS, TimeUnit.SECONDS))
                            }
                        }
                    held.await()
                    val edit = async(Dispatchers.IO) { refused(change) }
                    withTimeout(TimeUnit.SECONDS.toMillis(WAIT_SECONDS)) { while (lockWaits() == 0) delay(POLL_MILLIS) }
                    release.countDown()
                    moderation.await()
                    assertEquals(ErrorCode.NOT_FOUND, edit.await())
                    assertEquals("Title 100% $id", jdbc.queryForObject("select title from posts where id = ?", String::class.java, id))
                    assertEquals(0, jdbc.queryForObject("select count(*) from comments where body = 'late'", Int::class.java))
                }
            }
        }

    // Only this schema's table: other test runs share the server.
    private fun lockWaits(): Int =
        jdbc.queryForObject(
            """
            select count(*) from pg_locks w join pg_stat_activity a on a.pid = w.pid
             where not w.granted and exists (
               select 1 from pg_locks t where t.pid = w.pid and t.relation = 'posts'::regclass)
            """,
            Int::class.java,
        ) ?: 0

    @Test
    fun `the audit log refuses changes`() {
        jdbc.update(
            "insert into admin_audit_log (id, actor_id, action, target_type, target_id, detail, created_at) " +
                "values ('e', 'root', 'post.hide', 'post', 'p1', '{}', now())",
        )
        for (sql in listOf("update admin_audit_log set action = 'x'", "delete from admin_audit_log")) {
            assertFailsWith<DataAccessException>(sql) { jdbc.update(sql) }
        }
    }

    @Test
    fun `an admin who may no longer act is refused before anything is read`() =
        runBlocking {
            for ((id, code) in listOf(
                FakeMemberPort.WITHDRAWN to ErrorCode.FORBIDDEN,
                FakeMemberPort.DOWN to ErrorCode.SERVICE_UNAVAILABLE,
            )) {
                for (call in listOf<suspend () -> Unit>(
                    { admin().search(id, PostFilter(), PageQuery.of(), newest) },
                    { admin().get(id, "none") },
                    { admin().edit(id, "none", "t", "c") },
                    { admin().hide(id, "none", reason) },
                    { admin().unhide(id, "none", reason) },
                    { admin().dismissReports(id, "none", reason) },
                    { admin().remove(id, "none") },
                    { ContentAuditService(audit, FakeMemberPort(), tx).list(id, AuditFilter(), PageQuery.of()) },
                )) {
                    assertEquals(code, refused(call))
                }
                assertEquals(ErrorCode.BAD_REQUEST, refused { admin().edit(id, "none", " ", "c") }, "the text comes first")
            }
        }

    private companion object {
        const val WAIT_SECONDS = 10L
        const val POLL_MILLIS = 20L
    }
}
