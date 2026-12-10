package com.matoo.board.application.service.file

import com.matoo.board.application.model.StoredFile
import com.matoo.board.application.model.StoredObjectHead
import com.matoo.board.application.model.UploadInstructions
import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.File
import com.matoo.board.domain.model.FileStatus
import com.matoo.board.domain.model.StorageProvider
import com.matoo.board.testsupport.NoopTxExecutor
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.io.InputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Security regression test (defect 1, file info IDOR): presignCallback must check the owner before
 * returning ACTIVE. Another user's ACTIVE fileId must not leak storageKey/fileName/mimeType
 * and must return null, while the owner's own files are returned normally. A file without an owner is refused
 * to everyone (deny by default).
 *
 * An application service unit test with port/out replaced by hand-written fakes (no external infrastructure).
 */
class FileServicePresignCallbackTest {
    private class FakeStoragePort(
        private val head: StoredObjectHead? = null,
    ) : FileStoragePort {
        val deleted = mutableListOf<String>()

        override fun provider(): StorageProvider = StorageProvider.S3

        override fun publicUrl(key: String): String = "https://example/$key"

        override suspend fun upload(
            key: String,
            inputStream: InputStream,
            contentType: String,
        ): StoredFile = throw NotImplementedError("not used")

        override suspend fun download(key: String): ByteArray = throw NotImplementedError("not used")

        override suspend fun delete(key: String) {
            deleted += key
        }

        override suspend fun exists(key: String): Boolean = throw NotImplementedError("not used")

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
    }

    private class FakeCommandPort : FileCommandPort {
        var markUploadedCalls = 0
        val deletedIds = mutableListOf<String>()

        override fun save(data: File): File = data

        override fun deleteById(id: IdType) {
            deletedIds += id
        }

        override fun markUploaded(
            fileId: String,
            userId: String,
        ): Boolean {
            markUploadedCalls++
            return true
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
    ) = FileService(storage, command, query, NoopTxExecutor())

    private val pngPrefix = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)

    @Test
    fun `presignCallback activates a stored object whose bytes match the signed type`() {
        val command = FakeCommandPort()
        val storage = FakeStoragePort(StoredObjectHead(size = 123, prefix = pngPrefix))
        val svc = service(FakeQueryPort(pendingFile("p-1")), command, storage)

        val result = runBlocking { svc.presignCallback(userId = "owner", fileId = "p-1") }

        assertEquals("p-1", result?.fileId)
        assertEquals(1, command.markUploadedCalls)
        assertTrue(storage.deleted.isEmpty())
    }

    @Test
    fun `presignCallback removes and refuses an object that is not the signed type`() {
        val command = FakeCommandPort()
        val storage = FakeStoragePort(StoredObjectHead(size = 20, prefix = "<html><script>".toByteArray()))
        val svc = service(FakeQueryPort(pendingFile("p-2")), command, storage)

        val error = assertFailsWith<DomainException> { runBlocking { svc.presignCallback(userId = "owner", fileId = "p-2") } }

        assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, error.errorCode)
        assertEquals(listOf("files/p-2/secret.png"), storage.deleted)
        assertEquals(listOf("p-2"), command.deletedIds)
        assertEquals(0, command.markUploadedCalls)
    }

    @Test
    fun `presignCallback removes and refuses an object over the size limit`() {
        val command = FakeCommandPort()
        val storage = FakeStoragePort(StoredObjectHead(size = File.MAX_BYTES + 1, prefix = pngPrefix))
        val svc = service(FakeQueryPort(pendingFile("p-3")), command, storage)

        val error = assertFailsWith<DomainException> { runBlocking { svc.presignCallback(userId = "owner", fileId = "p-3") } }

        assertEquals(ErrorCode.PAYLOAD_TOO_LARGE, error.errorCode)
        assertEquals(listOf("p-3"), command.deletedIds)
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
        assertEquals("owner", result?.userId)
        assertEquals("files/file-2/secret.png", result?.storageKey)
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
