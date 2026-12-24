package com.matoo.board.application.service.file

import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.domain.model.File
import com.matoo.board.domain.model.FileStatus
import com.matoo.board.testsupport.FakeMemberPort
import com.matoo.core.constant.IdType
import com.matoo.core.storage.ObjectStoragePort
import com.matoo.core.storage.StorageProvider
import com.matoo.core.storage.StoredObjectHead
import com.matoo.core.storage.UploadInstructions
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.testsupport.NoopTxExecutor
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Security regression test (defect 1, file info IDOR): presignCallback must check the owner before
 * returning ACTIVE. Another user's ACTIVE fileId must not leak its name, type or URL
 * and must return null, while the owner's own files are returned normally. A file without an owner is refused
 * to everyone (deny by default).
 *
 * An application service unit test with port/out replaced by hand-written fakes (no external infrastructure).
 */
class FileServicePresignCallbackTest {
    private class FakeStoragePort(
        private val head: StoredObjectHead? = null,
        private val failDelete: Boolean = false,
    ) : ObjectStoragePort {
        val deleted = mutableListOf<String>()

        override fun provider(): StorageProvider = StorageProvider.S3

        override fun publicUrl(key: String): String = "https://example/$key"

        override suspend fun put(
            key: String,
            contentType: String,
            bytes: ByteArray,
        ) = error("not used")

        override suspend fun delete(key: String) {
            if (failDelete) error("store down")
            deleted += key
        }

        override suspend fun readHead(
            key: String,
            length: Int,
        ): StoredObjectHead? = head

        override suspend fun signUpload(
            key: String,
            contentType: String,
            size: Long,
        ): UploadInstructions = throw NotImplementedError("not used")
    }

    private class FakeQueryPort(
        private val stored: File?,
    ) : FileQueryPort {
        override fun findById(id: IdType): File? = stored?.takeIf { it.fileId == id }

        override fun findStalePending(
            before: Instant,
            limit: Int,
        ): List<File> = listOfNotNull(stored?.takeIf { it.status == FileStatus.PENDING })
    }

    private class FakeCommandPort(
        private val activates: Boolean = true,
    ) : FileCommandPort {
        var markUploadedCalls = 0
        val deletedIds = mutableListOf<String>()
        val purgedIds = mutableListOf<String>()

        override fun save(data: File): File = data

        override fun deleteById(
            id: IdType,
            uploadableSince: Instant,
        ): Boolean = deletedIds.add(id)

        override fun claimPending(id: IdType): Boolean {
            deletedIds += id
            return true
        }

        override fun purge(id: IdType): Boolean {
            purgedIds += id
            return true
        }

        override fun markUploaded(
            fileId: String,
            userId: String,
        ): Boolean {
            markUploadedCalls++
            return activates
        }
    }

    private fun activeFile(
        fileId: String,
        ownerId: String?,
    ) = File(
        fileId = fileId,
        userId = ownerId,
        storageKey = "files/$fileId/secret.png",
        storage = StorageProvider.S3,
        fileName = "secret.png",
        mimeType = "image/png",
        fileSize = 123L,
        status = FileStatus.ACTIVE,
    )

    private fun pendingFile(fileId: String) = activeFile(fileId, ownerId = "owner").copy(status = FileStatus.PENDING)

    private fun service(
        query: FakeQueryPort,
        command: FakeCommandPort,
        storage: FakeStoragePort = FakeStoragePort(),
    ) = FileService(storage, command, query, NoopTxExecutor(), FakeMemberPort())

    private val pngPrefix = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)

    @Test
    fun `presignCallback activates a stored object whose bytes match the signed type`() {
        val command = FakeCommandPort()
        val storage = FakeStoragePort(StoredObjectHead(size = 123, prefix = pngPrefix, contentType = "image/png"))
        val svc = service(FakeQueryPort(pendingFile("p-1")), command, storage)

        val result = runBlocking { svc.presignCallback(userId = "owner", fileId = "p-1") }

        assertEquals("p-1", result?.fileId)
        assertEquals(1, command.markUploadedCalls)
        assertTrue(storage.deleted.isEmpty())
    }

    @Test
    fun `presignCallback removes and refuses an object that is not the signed type`() {
        val command = FakeCommandPort()
        val storage = FakeStoragePort(StoredObjectHead(size = 123, prefix = "<html><script>".toByteArray(), contentType = "image/png"))
        val svc = service(FakeQueryPort(pendingFile("p-2")), command, storage)

        val error = assertFailsWith<DomainException> { runBlocking { svc.presignCallback(userId = "owner", fileId = "p-2") } }

        assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, error.errorCode)
        assertEquals(listOf("files/p-2/secret.png"), storage.deleted)
        assertTrue(command.deletedIds.isEmpty(), "the record stays pending for the sweep")
        assertEquals(0, command.markUploadedCalls)
    }

    @Test
    fun `presignCallback removes and refuses an object over the size limit`() {
        val command = FakeCommandPort()
        val storage = FakeStoragePort(StoredObjectHead(size = File.MAX_BYTES + 1, prefix = pngPrefix, contentType = "image/png"))
        val svc = service(FakeQueryPort(pendingFile("p-3")), command, storage)

        val error = assertFailsWith<DomainException> { runBlocking { svc.presignCallback(userId = "owner", fileId = "p-3") } }

        assertEquals(ErrorCode.PAYLOAD_TOO_LARGE, error.errorCode)
        assertEquals(listOf("files/p-3/secret.png"), storage.deleted)
    }

    @Test
    fun `presignCallback refuses an object of another size than signed`() {
        val storage = FakeStoragePort(StoredObjectHead(size = 124, prefix = pngPrefix, contentType = "image/png"))
        val svc = service(FakeQueryPort(pendingFile("p-5")), FakeCommandPort(), storage)

        val error = assertFailsWith<DomainException> { runBlocking { svc.presignCallback(userId = "owner", fileId = "p-5") } }

        assertEquals(ErrorCode.BAD_REQUEST, error.errorCode)
        assertEquals(listOf("files/p-5/secret.png"), storage.deleted)
    }

    @Test
    fun `presignCallback refuses png bytes that the store serves as html`() {
        val storage = FakeStoragePort(StoredObjectHead(size = 123, prefix = pngPrefix, contentType = "text/html; charset=utf-8"))
        val svc = service(FakeQueryPort(pendingFile("p-6")), FakeCommandPort(), storage)

        val error = assertFailsWith<DomainException> { runBlocking { svc.presignCallback(userId = "owner", fileId = "p-6") } }

        assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, error.errorCode)
        assertEquals(listOf("files/p-6/secret.png"), storage.deleted)
    }

    @Test
    fun `presignCallback accepts a stored type with parameters and another case`() {
        val storage = FakeStoragePort(StoredObjectHead(size = 123, prefix = pngPrefix, contentType = "Image/PNG; x=1"))
        val svc = service(FakeQueryPort(pendingFile("p-7")), FakeCommandPort(), storage)

        assertEquals("p-7", runBlocking { svc.presignCallback(userId = "owner", fileId = "p-7") }?.fileId)
    }

    @Test
    fun `presignCallback answers null when a delete won the race`() {
        val storage = FakeStoragePort(StoredObjectHead(size = 123, prefix = pngPrefix, contentType = "image/png"))
        val svc = service(FakeQueryPort(pendingFile("p-8")), FakeCommandPort(activates = false), storage)

        assertNull(runBlocking { svc.presignCallback(userId = "owner", fileId = "p-8") })
    }

    @Test
    fun `sweep removes stale pending objects and records`() {
        val command = FakeCommandPort()
        val storage = FakeStoragePort()
        val svc = service(FakeQueryPort(pendingFile("p-9")), command, storage)

        assertEquals(1, runBlocking { svc.sweepStalePending(Instant.now()) })
        assertEquals(listOf("files/p-9/secret.png"), storage.deleted)
        assertEquals(listOf("p-9"), command.deletedIds)
        assertEquals(listOf("p-9"), command.purgedIds)
    }

    @Test
    fun `sweep removes a withdrawn member's stale file as well`() {
        val storage = FakeStoragePort()
        val svc = service(FakeQueryPort(pendingFile("p-11").copy(userId = FakeMemberPort.WITHDRAWN)), FakeCommandPort(), storage)

        assertEquals(1, runBlocking { svc.sweepStalePending(Instant.now()) })
        assertEquals(listOf("files/p-11/secret.png"), storage.deleted)
    }

    @Test
    fun `sweep keeps the claimed row when the object delete fails, for a retry`() {
        val command = FakeCommandPort()
        val svc = service(FakeQueryPort(pendingFile("p-10")), command, FakeStoragePort(failDelete = true))

        assertEquals(0, runBlocking { svc.sweepStalePending(Instant.now()) })
        assertEquals(listOf("p-10"), command.deletedIds)
        assertTrue(command.purgedIds.isEmpty())
    }

    @Test
    fun `presignCallback returns null while the object is not uploaded yet`() {
        val command = FakeCommandPort()
        val svc = service(FakeQueryPort(pendingFile("p-4")), command)

        assertNull(runBlocking { svc.presignCallback(userId = "owner", fileId = "p-4") })
        assertEquals(0, command.markUploadedCalls)
    }

    @Test
    fun `presignCallback returns null for another user's ACTIVE file (no metadata leak)`() {
        val command = FakeCommandPort()
        val svc = service(FakeQueryPort(activeFile("file-1", ownerId = "owner")), command)

        val result = runBlocking { svc.presignCallback(userId = "attacker", fileId = "file-1") }

        assertNull(result, "foreign-owned file must not be exposed")
        assertEquals(0, command.markUploadedCalls)
    }

    @Test
    fun `presignCallback returns file info for the owner's own ACTIVE file`() {
        val svc = service(FakeQueryPort(activeFile("file-2", ownerId = "owner")), FakeCommandPort())

        val result = runBlocking { svc.presignCallback(userId = "owner", fileId = "file-2") }

        assertEquals("file-2", result?.fileId)
        assertEquals("secret.png", result?.fileName)
        assertEquals(123L, result?.size)
        assertEquals("https://example/files/file-2/secret.png", result?.url)
    }

    @Test
    fun `presignCallback refuses an ACTIVE file with no owner`() {
        val svc = service(FakeQueryPort(activeFile("file-3", ownerId = null)), FakeCommandPort())

        val result = runBlocking { svc.presignCallback(userId = "anyone", fileId = "file-3") }

        assertNull(result)
    }

    @Test
    fun `presignCallback returns null when the file does not exist`() {
        val svc = service(FakeQueryPort(stored = null), FakeCommandPort())

        val result = runBlocking { svc.presignCallback(userId = "owner", fileId = "missing") }

        assertNull(result)
    }
}
