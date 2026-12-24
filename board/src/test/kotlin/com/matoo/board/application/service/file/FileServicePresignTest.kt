package com.matoo.board.application.service.file

import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.domain.model.File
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
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Presign signs only allowlisted content within the limit under server-made keys; delete is the owner's alone. */
class FileServicePresignTest {
    private class RecordingStorage : ObjectStoragePort {
        val signed = mutableListOf<Pair<String, String>>()
        val deleted = mutableListOf<String>()

        override fun provider(): StorageProvider = StorageProvider.SUPABASE

        override fun publicUrl(key: String): String = "https://example/$key"

        override suspend fun put(
            key: String,
            contentType: String,
            bytes: ByteArray,
        ) = error("not used")

        override suspend fun delete(key: String) {
            deleted += key
        }

        override suspend fun readHead(
            key: String,
            length: Int,
        ): StoredObjectHead? = null

        override suspend fun signUpload(
            key: String,
            contentType: String,
            size: Long,
        ): UploadInstructions {
            signed += key to contentType
            return UploadInstructions("PUT", "https://example/upload/$key", mapOf("Content-Type" to contentType), 60)
        }
    }

    private class Files :
        FileCommandPort,
        FileQueryPort {
        val saved = mutableListOf<File>()
        val deletedIds = mutableListOf<String>()

        override fun save(data: File): File = data.also { saved += it }

        override fun deleteById(
            id: IdType,
            uploadableSince: Instant,
        ): Boolean = deletedIds.add(id)

        override fun claimPending(id: IdType) = true

        override fun purge(id: IdType) = true

        override fun markUploaded(
            fileId: String,
            userId: String,
        ): Boolean = true

        override fun findById(id: IdType): File? = saved.firstOrNull { it.fileId == id }

        override fun findStalePending(
            before: Instant,
            limit: Int,
        ): List<File> = emptyList()
    }

    private val storage = RecordingStorage()
    private val files = Files()
    private val service = FileService(storage, files, files, NoopTxExecutor(), FakeMemberPort())

    private fun presign(
        name: String = "photo.PNG",
        type: String = "image/png",
        size: Long = 100,
        userId: String = "u-1",
    ) = runBlocking { service.presign(userId, PresignCommand(name, type, size)) }

    @Test
    fun `presign answers how to upload under a server-made key, whatever the client names it`() {
        val result = presign(name = "../../evil.html")

        val (key, type) = storage.signed.single()
        assertTrue(key.matches(Regex("files/[0-9A-Za-z-]+\\.png")), key)
        assertEquals("image/png", type)
        assertEquals("PUT", result.method)
        assertEquals(mapOf("Content-Type" to "image/png"), result.headers)
        assertEquals("https://example/upload/$key", result.uploadUrl)
        assertEquals("https://example/$key", result.url)
        assertEquals(60, result.expiresIn)
        val saved = files.saved.single()
        assertEquals(result.fileId, saved.fileId)
        assertEquals("evil.html", saved.fileName)
        assertEquals(StorageProvider.SUPABASE, saved.storage)
    }

    @Test
    fun `presign drops bidi format characters and caps the name in code points`() {
        presign(name = "invoice\u202Efdp.exe")
        presign(name = "😀".repeat(300))

        assertEquals("invoicefdp.exe", files.saved[0].fileName)
        val capped = checkNotNull(files.saved[1].fileName)
        assertEquals(255, capped.codePointCount(0, capped.length))
        assertTrue(!Character.isHighSurrogate(capped.last()))
    }

    @Test
    fun `presign refuses a type off the allowlist, an empty size and an oversized one`() {
        assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, assertThrows<DomainException> { presign(type = "text/html") }.errorCode)
        assertEquals(ErrorCode.BAD_REQUEST, assertThrows<DomainException> { presign(size = 0) }.errorCode)
        assertEquals(ErrorCode.PAYLOAD_TOO_LARGE, assertThrows<DomainException> { presign(size = File.MAX_BYTES + 1) }.errorCode)
        assertTrue(storage.signed.isEmpty())
    }

    @Test
    fun `delete removes the owner's object, then the row`() {
        val fileId = presign().fileId

        assertTrue(runBlocking { service.delete("u-1", fileId) })

        assertEquals(listOf(files.saved.single().storageKey), storage.deleted)
        assertEquals(listOf(fileId), files.deletedIds)
    }

    @Test
    fun `delete reads someone else's file and a missing one alike, touching nothing`() {
        val fileId = presign().fileId

        assertFalse(runBlocking { service.delete("u-2", fileId) })
        assertFalse(runBlocking { service.delete("u-1", "missing") })

        assertTrue(storage.deleted.isEmpty())
        assertTrue(files.deletedIds.isEmpty())
    }

    @Test
    fun `a withdrawn member cannot presign, confirm or delete`() = assertRefused(FakeMemberPort.WITHDRAWN, ErrorCode.FORBIDDEN)

    @Test
    fun `file requests are unavailable while the member check is down`() = assertRefused(FakeMemberPort.DOWN, ErrorCode.SERVICE_UNAVAILABLE)

    /** The member is checked before the type and before the file is looked up, so no request reads or changes anything. */
    private fun assertRefused(
        userId: String,
        expected: ErrorCode,
    ) {
        val own =
            File(
                fileId = "own",
                userId = userId,
                storageKey = "files/own.png",
                storage = StorageProvider.SUPABASE,
                fileName = "own.png",
                mimeType = "image/png",
                fileSize = 100,
            )
        files.saved += own

        assertEquals(expected, assertThrows<DomainException> { presign(userId = userId) }.errorCode)
        assertEquals(expected, assertThrows<DomainException> { presign(type = "text/html", userId = userId) }.errorCode)
        listOf("own", "missing").forEach { id ->
            assertEquals(expected, assertThrows<DomainException> { runBlocking { service.presignCallback(userId, id) } }.errorCode)
            assertEquals(expected, assertThrows<DomainException> { runBlocking { service.delete(userId, id) } }.errorCode)
        }

        assertEquals(listOf(own), files.saved)
        assertTrue(files.deletedIds.isEmpty())
        assertTrue(storage.signed.isEmpty())
        assertTrue(storage.deleted.isEmpty())
    }
}
