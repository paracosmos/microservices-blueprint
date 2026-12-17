package com.matoo.board

import com.matoo.board.adapter.out.storage.GuardedFileStorage
import com.matoo.board.application.model.FileFilter
import com.matoo.board.application.model.FileSort
import com.matoo.board.application.model.FileState
import com.matoo.board.application.port.out.file.AdminFilePort
import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.application.service.file.AdminFileService
import com.matoo.board.application.service.file.FileService
import com.matoo.board.testsupport.FakeFileStorage
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.testsupport.PostgresTest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** What administrators do to files, on the migrated PostgreSQL schema; only the store is a fake. */
@PostgresTest
class AdminFileTest {
    @Autowired
    lateinit var port: AdminFilePort

    @Autowired
    lateinit var commands: FileCommandPort

    @Autowired
    lateinit var queries: FileQueryPort

    @Autowired
    lateinit var audit: AuditPort

    @Autowired
    lateinit var tx: TxExecutor

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val newest = Sort.desc(FileSort.CREATED_AT)
    private val store = FakeFileStorage()

    private fun service(storage: FileStoragePort = store) = AdminFileService(port, commands, storage, FakeMemberPort(), audit, tx)

    private val members get() = FileService(store, commands, queries, tx, FakeMemberPort())

    @BeforeEach
    fun files() {
        jdbc.execute("delete from files")
        // Not a DELETE, which the table refuses.
        jdbc.execute("truncate admin_audit_log")
        add("old", "ACTIVE", "'2026-12-01T00:00:00Z'")
        add("active", "ACTIVE", "now()")
        add("pending", "PENDING", "now() + interval '1 second'")
        jdbc.update("insert into files (id, storage_key, status) values ('legacy', 'k-legacy', 'ACTIVE')")
    }

    private fun add(
        id: String,
        status: String,
        createdAt: String,
    ) = jdbc.update(
        "insert into files (id, owner_id, storage_key, file_name, mime_type, size, status, created_at) " +
            "values (?, 'kim', ?, 'a.png', 'image/png', 5, ?, $createdAt)",
        id,
        "k-$id",
        status,
    )

    private suspend fun ids(
        filter: FileFilter,
        sort: Sort<FileSort> = newest,
    ) = service().search("root", filter, PageQuery.of(), sort).items.map { it.id }

    private suspend fun audited() =
        tx.readTx { audit.find(AuditFilter(action = "file.delete"), PageQuery.of()) }.items.map { it.targetId to it.detail }

    private suspend fun refused(call: suspend () -> Unit) = assertFailsWith<DomainException> { call() }.errorCode

    @Test
    fun `files are listed by state, owner and day, rows without a time last`() =
        runBlocking {
            assertEquals(listOf("pending", "active", "old", "legacy"), ids(FileFilter()))
            assertEquals(listOf("old", "active", "pending", "legacy"), ids(FileFilter(), Sort.asc(FileSort.CREATED_AT)))
            assertEquals(listOf("pending", "active", "old"), ids(FileFilter(ownerId = "kim")))
            assertEquals(listOf("old"), ids(FileFilter(period = DateRange.parse("2026-12-01", "2026-12-01"))))
            service().remove("root", "active")
            assertEquals(listOf("active"), ids(FileFilter(state = FileState.DELETED)), "pending again, but listed as deleted only")
            assertEquals(listOf("pending"), ids(FileFilter(state = FileState.PENDING)))
            assertEquals(listOf("old", "legacy"), ids(FileFilter(state = FileState.ACTIVE)))

            val page = service().search("root", FileFilter(), PageQuery.of(), newest)
            val urls = page.items.associate { it.id to it.url }
            assertEquals("https://files.example/k-old", urls["old"])
            assertNull(urls["active"])
            val legacy = page.items.last()
            assertEquals(listOf(null, null, null, null, null), legacy.run { listOf(ownerId, fileName, mimeType, size, createdAt) })
            assertEquals(4, page.totalElements)
        }

    @Test
    fun `an object uploaded again after the removal is deleted by a repeat and by the sweep`() =
        runBlocking {
            service().remove("root", "active")
            service().remove("root", "active")
            assertEquals(listOf("k-active", "k-active"), store.deleted)
            assertEquals(listOf("active" to mapOf<String, Any?>("ownerId" to "kim")), audited())
            assertFalse(tx.tx { commands.markUploaded("active", "kim") }, "a deleted file is not activated")
            assertNull(members.presignCallback("kim", "active"))

            members.sweepStalePending(Instant.now().plus(Duration.ofHours(4)))
            assertEquals(3, store.deleted.count { it == "k-active" })
            assertEquals(ErrorCode.NOT_FOUND, refused { service().remove("root", "active") })
            assertEquals(1, audited().size)
        }

    @Test
    fun `an old file stays deleted, and its owner's removal follows the same rule`() =
        runBlocking {
            service().remove("root", "old")
            service().remove("root", "legacy")
            for (id in listOf("old", "legacy", "none")) assertEquals(ErrorCode.NOT_FOUND, refused { service().remove("root", id) })
            assertEquals(setOf("old" to "kim", "legacy" to null), audited().map { it.first to it.second["ownerId"] }.toSet())

            assertEquals(true, members.delete("kim", "active"))
            assertEquals(1, jdbc.queryForObject("select count(*) from files where id = 'active' and status = 'PENDING'", Int::class.java))
        }

    @Test
    fun `nothing changes while storage is off or fails, and the list still works`() =
        runBlocking {
            for (storage in listOf(
                GuardedFileStorage(store, enabled = false),
                GuardedFileStorage(FakeFileStorage(IOException("down")), enabled = true),
            )) {
                assertEquals(ErrorCode.SERVICE_UNAVAILABLE, refused { service(storage).remove("root", "active") })
            }
            assertEquals(FileState.ACTIVE, tx.readTx { port.find("active") }?.state)
            assertEquals(emptyList(), audited())
            val off = service(GuardedFileStorage(store, enabled = false)).search("root", FileFilter(), PageQuery.of(), newest)
            assertEquals(4 to setOf(null), off.items.size to off.items.map { it.url }.toSet())
        }

    @Test
    fun `an admin who may no longer act is refused`() =
        runBlocking {
            for ((id, code) in listOf(
                FakeMemberPort.WITHDRAWN to ErrorCode.FORBIDDEN,
                FakeMemberPort.DOWN to ErrorCode.SERVICE_UNAVAILABLE,
            )) {
                assertEquals(code, refused { service().search(id, FileFilter(), PageQuery.of(), newest) })
                assertEquals(code, refused { service().remove(id, "none") })
            }
        }
}
