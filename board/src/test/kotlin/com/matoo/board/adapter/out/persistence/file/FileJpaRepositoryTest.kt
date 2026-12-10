package com.matoo.board.adapter.out.persistence.file

import com.matoo.board.domain.model.FileStatus
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.data.repository.findByIdOrNull
import org.springframework.test.context.ActiveProfiles
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The conditional updates the presign callback and the sweep rely on. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class FileJpaRepositoryTest {
    @Autowired
    lateinit var files: FileJpaRepository

    private fun pending(id: String) =
        files.save(
            FileEntity(fileId = id, userId = "owner", relatedId = null, relatedType = null, storageKey = "files/$id.png", createdAt = null),
        )

    @Test
    fun `activate needs the owner and a pending file`() {
        pending("f-1")

        assertEquals(0, files.activate("f-1", "other"))
        assertEquals(1, files.activate("f-1", "owner"))
        assertEquals(0, files.activate("f-1", "owner"))
        assertEquals(FileStatus.ACTIVE, files.findByIdOrNull("f-1")?.status)
    }

    @Test
    fun `the sweep finds pending files only and removes them only while pending`() {
        pending("f-2")
        pending("f-3")
        files.activate("f-3", "owner")
        val later = Instant.now().plusSeconds(1)

        val stale = files.findStalePendingIncludingDeleted(later, 10)

        assertEquals(listOf("f-2"), stale.map { it.fileId })
        assertEquals(0, files.softDeletePendingById("f-3"))
        assertEquals(0, files.purgeDeletedPending("f-2"))
        assertEquals(1, files.softDeletePendingById("f-2"))
        assertNull(files.findByIdOrNull("f-2"))
        assertEquals(listOf("f-2"), files.findStalePendingIncludingDeleted(later, 10).map { it.fileId })
        assertEquals(1, files.purgeDeletedPending("f-2"))
        assertEquals(0L, files.countPendingIncludingDeleted("f-2"))
    }

    @Test
    fun `the adapter answers through the same conditions`() {
        val adapter = FilePersistenceAdapter(files, FileMapper())
        pending("f-4")
        pending("f-5")

        assertEquals(listOf("f-4", "f-5"), adapter.findStalePending(Instant.now().plusSeconds(1), 10).map { it.fileId })
        assertEquals(true, adapter.markUploaded("f-4", "owner"))
        assertEquals(false, adapter.claimPending("f-4"))
        assertEquals(true, adapter.claimPending("f-5"))
        assertEquals(true, adapter.claimPending("f-5"), "a deleted pending file stays claimable")
        assertEquals(true, adapter.purge("f-5"))
        assertEquals(false, adapter.claimPending("f-5"))
    }
}
