package com.matoo.board.domain

import com.matoo.board.domain.model.FileType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals

class FileTypeTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `recognizes accepted types by their content`() {
        assertEquals(FileType.PNG, FileType.detect(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0)))
        assertEquals(FileType.JPEG, FileType.detect(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals(FileType.PDF, FileType.detect("%PDF-1.7".toByteArray()))
        assertEquals(FileType.WEBP, FileType.detect("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray()))
        assertEquals(FileType.GIF, FileType.detect("GIF89a".toByteArray()))
    }

    @Test
    fun `refuses html, short and unknown content with 415`() {
        listOf("<!doctype html><script>".toByteArray(), bytes(0xFF), "RIFF0000WAVE".toByteArray()).forEach {
            val error = assertThrows<DomainException> { FileType.detect(it) }
            assertEquals(ErrorCode.UNSUPPORTED_MEDIA_TYPE, error.errorCode)
        }
    }

    @Test
    fun `accepts a declared type only from the allowlist`() {
        assertEquals(FileType.PNG, FileType.declared("IMAGE/PNG; charset=binary"))
        assertThrows<DomainException> { FileType.declared("text/html") }
    }
}
