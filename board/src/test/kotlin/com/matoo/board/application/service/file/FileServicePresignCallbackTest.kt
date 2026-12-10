package com.matoo.board.application.service.file

import com.matoo.board.application.model.StoredFile
import com.matoo.board.application.model.UploadInstructions
import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.File
import com.matoo.board.domain.model.FileStatus
import com.matoo.board.domain.model.StorageProvider
import com.matoo.board.testsupport.NoopTxExecutor
import com.matoo.core.constant.IdType
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.io.InputStream
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Security regression test (defect 1, file info IDOR): presignCallback must check the owner before
 * returning ACTIVE. Another user's ACTIVE fileId must not leak storageKey/fileName/mimeType
 * and must return null, while the owner's own files are returned normally. A file without an owner is refused
 * to everyone (deny by default).
 *
 * An application service unit test with port/out replaced by hand-written fakes (no external infrastructure).
 */
class FileServicePresignCallbackTest {
    private class FakeStoragePort : FileStoragePort {
        override fun provider(): StorageProvider = StorageProvider.S3

        override fun publicUrl(key: String): String = "https://example/$key"

        override suspend fun upload(
            key: String,
            inputStream: InputStream,
            contentType: String,
        ): StoredFile = throw NotImplementedError("not used")

        override suspend fun download(key: String): ByteArray = throw NotImplementedError("not used")

        override suspend fun delete(key: String) = throw NotImplementedError("not used")

        // Must not be called on the ACTIVE path (the owner check / ACTIVE return comes first).
        override suspend fun exists(key: String): Boolean = throw NotImplementedError("exists must not be called on ACTIVE path")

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

        override fun save(data: File): File = data

        override fun deleteById(id: IdType) {}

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

    private fun service(
        query: FakeQueryPort,
        command: FakeCommandPort,
    ) = FileService(FakeStoragePort(), command, query, NoopTxExecutor())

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
