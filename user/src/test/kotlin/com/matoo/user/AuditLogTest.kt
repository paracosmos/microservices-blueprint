package com.matoo.user

import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.PostgresTest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@PostgresTest
class AuditLogTest {
    @Autowired
    lateinit var audit: AuditPort

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private fun entry(
        id: String,
        at: String,
        actor: String = "log-a",
    ) = AuditEntry(actor, "member.suspend", "log-m", mapOf("reason" to "스팸 \"x\"", "ownerId" to null), id, Instant.parse(at))

    private suspend fun ids(
        filter: AuditFilter,
        page: PageQuery = PageQuery.of(),
    ) = tx.readTx { audit.find(filter, page) }.items.map { it.id }

    @Test
    fun `entries are listed newest first, filtered, and kept for good`() =
        runBlocking {
            val entries =
                listOf(
                    entry("log-1", "2026-12-01T00:00:00Z"),
                    entry("log-2", "2026-12-02T00:00:00Z"),
                    entry("log-3", "2026-12-02T00:00:00Z", actor = "log-b"),
                )
            tx.tx { entries.forEach(audit::append) }

            val all = AuditFilter(targetId = "log-m")
            val page = tx.readTx { audit.find(all, PageQuery.of(0, 2)) }
            assertEquals(listOf(entries[2], entries[1]) to 3L, page.items to page.totalElements)
            assertEquals("member", page.items[0].targetType)
            assertEquals(listOf("log-1"), ids(all, PageQuery.of(1, 2)))
            assertEquals(listOf("log-3"), ids(AuditFilter(actorId = "log-b")))
            assertEquals(listOf("log-1"), ids(all.copy(period = DateRange.parse(null, "2026-12-01"))))
            assertEquals(emptyList(), ids(all.copy(action = "member.withdraw")))

            for (sql in listOf("update admin_audit_log set action = 'x'", "delete from admin_audit_log")) {
                assertFailsWith<DataAccessException>(sql) { jdbc.update(sql) }
            }
        }
}
