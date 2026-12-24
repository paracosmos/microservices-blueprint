package com.matoo.user.application.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.support.PhotoSamples
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotoTest {
    private fun text(bytes: ByteArray) = String(bytes, Charsets.ISO_8859_1)

    @Test
    fun `a JPEG keeps its scans and loses its metadata`() {
        val photo = Photo.parse(PhotoSamples.jpeg(512, 512))
        assertEquals("image/jpeg", photo.contentType)
        val text = text(photo.bytes)
        listOf("Exif", "SECRET").forEach { assertFalse(it in text) }
        listOf(
            "\u00FF\u00E0\u0000\u0010JFIF\u0000\u0001\u0001\u0000\u0000\u0001\u0000\u0001\u0000\u0000\u00FF",
            "ICC_PROFILE",
            "\u0011\u00FF\u0000\"\u00FF\u00D03\u00FF\u00DA",
        ).forEach { assertTrue(it in text) }
        assertTrue(text.endsWith("D\u00FF\u00D9"))
        assertContentEquals(photo.bytes, Photo.parse(photo.bytes).bytes)
    }

    @Test
    fun `a WebP loses its metadata and the flags for it`() {
        val photo = Photo.parse(PhotoSamples.webpWithMetadata(256))
        assertEquals("image/webp", photo.contentType)
        assertFalse("SECRET" in text(photo.bytes))
        assertEquals(0x30, photo.bytes[20].toInt())
        assertEquals(photo.bytes.size - 8, photo.bytes[4].toInt() and 0xFF)
        assertContentEquals(photo.bytes, Photo.parse(photo.bytes).bytes)

        listOf(PhotoSamples.webp(512), PhotoSamples.losslessWebp(512)).forEach {
            assertContentEquals(it, Photo.parse(it).bytes)
        }
    }

    @Test
    fun `only a small square still photo passes`() {
        val size = "the photo must be square, at most 512 pixels a side"
        val damaged = "the photo is damaged"
        val format = "the photo must be WebP or JPEG"
        val jpeg = byteArrayOf(-1, 0xD8.toByte(), -1)
        listOf(
            PhotoSamples.jpeg(512, 256) to size,
            PhotoSamples.jpeg(513, 513) to size,
            PhotoSamples.webp(512, 511) to size,
            PhotoSamples.webp(0) to size,
            PhotoSamples.losslessWebp(1024) to size,
            PhotoSamples.webpWithLongHeader(256) to damaged,
            PhotoSamples.animatedWebp(256) to "the photo must not move",
            "\u0089PNG\r\n".toByteArray(Charsets.ISO_8859_1) to format,
            ByteArray(0) to format,
            "RIFF\u0000\u0000\u0000\u0000WEBP".toByteArray() to damaged,
            jpeg + 0xD9.toByte() to damaged,
            jpeg + byteArrayOf(1, 0, 2) to damaged,
        ).forEach { (bytes, reason) ->
            val e = assertFailsWith<DomainException> { Photo.parse(bytes) }
            assertEquals(reason, e.message)
            assertEquals(if (reason == format) ErrorCode.UNSUPPORTED_MEDIA_TYPE else ErrorCode.BAD_REQUEST, e.errorCode)
        }
    }

    @Test
    fun `a cut photo is refused as such`() {
        listOf(PhotoSamples.jpeg(512, 512), PhotoSamples.webpWithMetadata(256), PhotoSamples.losslessWebp(512)).forEach { whole ->
            val clean = Photo.parse(whole).bytes
            for (end in clean.indices) {
                assertFailsWith<DomainException>("cut at $end") { Photo.parse(clean.copyOf(end)) }
            }
        }
    }
}
