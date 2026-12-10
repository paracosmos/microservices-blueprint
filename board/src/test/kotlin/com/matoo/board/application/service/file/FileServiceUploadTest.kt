package com.matoo.board.application.service.file

import com.matoo.board.application.model.PresignCommand
import com.matoo.board.application.model.StoredFile
import com.matoo.board.application.model.StoredObjectHead
import com.matoo.board.application.model.UploadInstructions
import com.matoo.board.application.port.out.file.FileCommandPort
import com.matoo.board.application.port.out.file.FileQueryPort
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.File
import com.matoo.board.domain.model.StorageProvider
import com.matoo.board.testsupport.NoopTxExecutor
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DefaultDataBufferFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.codec.multipart.FilePart
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.io.InputStream
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Upload and presign accept only allowlisted content, within the size limit, under server-made keys. */
class FileServiceUploadTest {
    private class RecordingStorage : FileStoragePort {
        val uploads = mutableListOf<Pair<String, String>>()
        val signed = mutableListOf<Pair<String, String>>()

        override fun provider(): StorageProvider = StorageProvider.S3

        override fun publicUrl(key: String): String = "https://example/$key"

        override suspend fun upload(
            key: String,
            inputStream: InputStream,
            contentType: String,
        ): StoredFile {
            uploads += key to contentType
            return StoredFile(key = key, url = publicUrl(key))
        }

        override suspend fun download(key: String): ByteArray = ByteArray(0)

        override suspend fun delete(key: String) = Unit

        override suspend fun exists(key: String): Boolean = true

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
            return UploadInstructions(
                provider = StorageProvider.S3,
                method = "PUT",
                uploadUrl = "https://example/upload",
                headers = mapOf("Content-Type" to contentType),
                key = key,
                expiresInSec = 60,
                url = publicUrl(key),
            )
        }
    }

    private class Files :
        FileCommandPort,
        FileQueryPort {
        val saved = mutableListOf<File>()

        override fun save(data: File): File = data.also { saved += it }

        override fun deleteById(id: IdType) = Unit

        override fun markUploaded(
            fileId: String,
            userId: String,
        ): Boolean = true

        override fun findById(id: IdType): File? = saved.firstOrNull { it.fileId == id }
    }

    private class FakeFilePart(
        private val name: String,
        private val declared: MediaType,
        private val chunks: List<ByteArray>,
    ) : FilePart {
        override fun name(): String = "file"

        override fun headers(): HttpHeaders = HttpHeaders().apply { contentType = declared }

        override fun content(): Flux<DataBuffer> = Flux.fromIterable(chunks).map { DefaultDataBufferFactory.sharedInstance.wrap(it) }

        override fun filename(): String = name

        override fun transferTo(dest: Path): Mono<Void> = Mono.empty()
    }

    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
    private val storage = RecordingStorage()
    private val files = Files()
    private val service = FileService(storage, files, files, NoopTxExecutor())

    @Test
    fun `stores the detected type under a server-made key, whatever the client claims`() {
        val part = FakeFilePart("../../evil.html", MediaType.TEXT_HTML, listOf(png))

        val info = runBlocking { service.upload("u-1", part) }

        val (key, type) = storage.uploads.single()
        assertTrue(key.matches(Regex("files/[0-9A-Z]+\\.png")), key)
        assertEquals("image/png", type)
        assertEquals("image/png", info.mimeType)
        assertEquals("evil.html", files.saved.single().fileName)
    }

    @Test
    fun `drops bidi format characters and caps the name in code points`() {
        val longName = "\uD83D\uDE00".repeat(300)
        runBlocking { service.upload("u-1", FakeFilePart("invoice\u202Efdp.exe", MediaType.IMAGE_PNG, listOf(png))) }
        runBlocking { service.upload("u-1", FakeFilePart(longName, MediaType.IMAGE_PNG, listOf(png))) }

        assertEquals("invoicefdp.exe", files.saved[0].fileName)
        val capped = checkNotNull(files.saved[1].fileName)
        assertEquals(255, capped.codePointCount(0, capped.length))
        assertTrue(!Character.isHighSurrogate(capped.last()))
    }

    @Test
    fun `refuses html content with 415`() {
        val part = FakeFilePart("a.png", MediaType.IMAGE_PNG, listOf("<html><script>".toByteArray()))

        val error = assertThrows<DomainException> { runBlocking { service.upload("u-1", part) } }

        assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, error.errorCode)
        assertTrue(storage.uploads.isEmpty())
    }

    @Test
    fun `stops reading an oversized upload with 413`() {
        val chunk = ByteArray(1024 * 1024)
        val part = FakeFilePart("big.png", MediaType.IMAGE_PNG, List(11) { if (it == 0) png + chunk else chunk })

        val error = assertThrows<DomainException> { runBlocking { service.upload("u-1", part) } }

        assertEquals(ErrorCode.PAYLOAD_TOO_LARGE, error.errorCode)
        assertTrue(storage.uploads.isEmpty())
    }

    @Test
    fun `presign signs only an allowlisted type within the limit`() {
        runBlocking { service.presign("u-1", PresignCommand("photo.PNG", "image/png", 100)) }
        assertTrue(
            storage.signed
                .single()
                .first
                .endsWith(".png"),
        )

        val html = assertThrows<DomainException> { runBlocking { service.presign("u-1", PresignCommand("a", "text/html", 1)) } }
        assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, html.errorCode)

        val big =
            assertThrows<DomainException> {
                runBlocking { service.presign("u-1", PresignCommand("a.png", "image/png", File.MAX_BYTES + 1)) }
            }
        assertEquals(ErrorCode.PAYLOAD_TOO_LARGE, big.errorCode)
    }
}
