package com.matoo.board

import com.matoo.board.application.model.CommentFilter
import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentStatus
import com.matoo.board.application.port.out.AdminCommentPort
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.CommentLoadPort
import com.matoo.board.application.service.comment.AdminCommentService
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.PostgresTest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** What administrators do to comments, on the migrated PostgreSQL schema. */
@PostgresTest
class AdminCommentTest {
    @Autowired
    lateinit var port: AdminCommentPort

    @Autowired
    lateinit var loads: CommentLoadPort

    @Autowired
    lateinit var commands: CommentCommandPort

    @Autowired
    lateinit var audit: AuditPort

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val newest = Sort.desc(CommentSort.CREATED_AT)
    private val service get() = AdminCommentService(port, loads, commands, FakeMemberPort(), audit, tx)

    @BeforeEach
    fun comments() {
        for (table in listOf("comments", "member_profiles")) jdbc.execute("delete from $table")
        // Not a DELETE, which the table refuses.
        jdbc.execute("truncate admin_audit_log")
        jdbc.update(
            "insert into member_profiles (user_id, nickname, status, version, updated_at) values ('kim', 'Kim', 'active', 1, now())",
        )
        for ((i, row) in listOf(
            listOf("c1", "p1", "kim", "Buy now!"),
            listOf("c2", "p1", "lee", "thanks"),
            listOf("c3", "p2", "kim", "BUY_NOW"),
        ).withIndex()) {
            jdbc.update(
                "insert into comments (id, post_id, author_id, body, created_at) values (?, ?, ?, ?, '2026-12-0${i + 1}T00:00:00Z')",
                *row.toTypedArray(),
            )
        }
    }

    private suspend fun ids(
        filter: CommentFilter,
        sort: Sort<CommentSort> = newest,
    ) = service.search("root", filter, PageQuery.of(), sort).items.map { it.id }

    @Test
    fun `comments are listed by state, post, author, text and day`() =
        runBlocking {
            jdbc.update("update comments set deleted_at = now() where id = 'c1'")
            assertEquals(listOf("c3", "c2", "c1"), ids(CommentFilter()))
            assertEquals(listOf("c1", "c2", "c3"), ids(CommentFilter(), Sort.asc(CommentSort.CREATED_AT)))
            assertEquals(listOf("c3", "c2"), ids(CommentFilter(status = CommentStatus.VISIBLE)))
            assertEquals(listOf("c1"), ids(CommentFilter(status = CommentStatus.DELETED)))
            assertEquals(listOf("c2", "c1"), ids(CommentFilter(postId = "p1")))
            assertEquals(listOf("c3", "c1"), ids(CommentFilter(authorId = "kim")))
            assertEquals(listOf("c3", "c1"), ids(CommentFilter(body = SearchText.parse("buy"))))
            assertEquals(listOf("c1"), ids(CommentFilter(body = SearchText.parse("now!"))))
            assertEquals(listOf("c3"), ids(CommentFilter(body = SearchText.parse("y_n"))))
            assertEquals(listOf("c2"), ids(CommentFilter(period = DateRange.parse("2026-12-02", "2026-12-02"))))
            val page = service.search("root", CommentFilter(), PageQuery.of(0, 2), newest)
            assertEquals(3L to listOf("Kim", null), page.totalElements to page.items.map { it.authorNickname })
        }

    @Test
    fun `a removal is recorded once`() =
        runBlocking {
            service.remove("root", "c1")
            for (id in listOf("c1", "none")) {
                assertEquals(ErrorCode.NOT_FOUND, assertFailsWith<DomainException> { service.remove("root", id) }.errorCode)
            }
            val entry = tx.readTx { audit.find(AuditFilter(), PageQuery.of()) }.items.single()
            assertEquals(listOf("root", "comment.delete", "c1"), listOf(entry.actorId, entry.action, entry.targetId))
            assertEquals(mapOf<String, Any?>("authorId" to "kim"), entry.detail)
        }

    @Test
    fun `an admin who may no longer act is refused`() =
        runBlocking {
            for ((id, code) in listOf(
                FakeMemberPort.WITHDRAWN to ErrorCode.FORBIDDEN,
                FakeMemberPort.DOWN to ErrorCode.SERVICE_UNAVAILABLE,
            )) {
                for (call in listOf<suspend () -> Unit>(
                    { service.search(id, CommentFilter(), PageQuery.of(), newest) },
                    { service.remove(id, "none") },
                )) {
                    assertEquals(code, assertFailsWith<DomainException> { call() }.errorCode)
                }
            }
        }
}
