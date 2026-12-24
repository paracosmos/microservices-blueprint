@file:Suppress("MagicNumber") // Offsets, markers and masks of the JPEG and WebP formats.

package com.matoo.user.application.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import java.io.ByteArrayOutputStream

/** A square photo without EXIF, XMP or comments, ready to store. Checked without decoding it. */
class Photo private constructor(
    val bytes: ByteArray,
    val contentType: String,
) {
    companion object {
        /** Largest upload, in bytes. */
        const val MAX_BYTES = 512 * 1024

        /** Longest side, in pixels. */
        const val MAX_SIDE = 512

        /** The type comes from the bytes, never from what the client says. */
        fun parse(bytes: ByteArray): Photo =
            when {
                bytes.startsWith(byteArrayOf(-1, 0xD8.toByte(), -1)) -> {
                    Photo(JpegCleaner(bytes).clean(), "image/jpeg")
                }

                bytes.startsWith("RIFF".toByteArray()) && bytes.startsWith("WEBP".toByteArray(), 8) -> {
                    Photo(WebpCleaner(bytes).clean(), "image/webp")
                }

                else -> {
                    throw DomainException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "the photo must be WebP or JPEG")
                }
            }
    }
}

private fun refuse(reason: String): Nothing = throw DomainException(ErrorCode.BAD_REQUEST, reason)

private fun damaged(): Nothing = refuse("the photo is damaged")

private fun checkSize(
    width: Int,
    height: Int,
) {
    if (width != height || width !in 1..Photo.MAX_SIDE) {
        refuse("the photo must be square, at most ${Photo.MAX_SIDE} pixels a side")
    }
}

private fun ByteArray.startsWith(
    prefix: ByteArray,
    at: Int = 0,
): Boolean = size >= at + prefix.size && prefix.indices.all { this[at + it] == prefix[it] }

/** The unsigned byte at [at]; the photo is damaged where it ends too early. */
private fun ByteArray.u8(at: Int): Int = (getOrNull(at) ?: damaged()).toInt() and 0xFF

private fun ByteArray.bigEndian16(at: Int): Int = (u8(at) shl 8) or u8(at + 1)

private fun ByteArray.littleEndian(
    at: Int,
    length: Int,
): Int = (0 until length).fold(0) { sum, i -> sum or (u8(at + i) shl (8 * i)) }

/** Copies the segments a decoder needs; whatever follows the image is left out. */
private class JpegCleaner(
    private val bytes: ByteArray,
) {
    private val out = ByteArrayOutputStream(bytes.size).apply { marker(START) }
    private var at = 2
    private var sized = false

    fun clean(): ByteArray {
        while (true) {
            val marker = nextMarker()
            if (marker == END) break
            segment(marker)
        }
        if (!sized) damaged()
        out.marker(END)
        return out.toByteArray()
    }

    private fun nextMarker(): Int {
        if (bytes.u8(at) != FILL) damaged()
        // Any number of 0xFF fill bytes may come before a marker.
        while (bytes.u8(at) == FILL) at++
        val marker = bytes.u8(at++)
        // These have no segment and no place between segments.
        if (marker < 0xC0 || marker in 0xD0..START) damaged()
        return marker
    }

    private fun segment(marker: Int) {
        val end = at + bytes.bigEndian16(at)
        if (end < at + 2 || end > bytes.size) damaged()
        val body = bytes.copyOfRange(at + 2, end)
        at = end
        if (marker in FRAMES && marker !in NOT_FRAMES) {
            checkSize(width = body.bigEndian16(3), height = body.bigEndian16(1))
            sized = true
        }
        kept(marker, body)?.let {
            out.marker(marker)
            out.write((it.size + 2) shr 8)
            out.write(it.size + 2)
            out.write(it)
        }
        if (marker == SCAN) scanData()
    }

    /** What a decoder needs of a segment; nothing for metadata and unknown ones. */
    private fun kept(
        marker: Int,
        body: ByteArray,
    ): ByteArray? =
        when (marker) {
            0xC8 -> null

            // Frames, Huffman and quantization tables, scans, restart interval.
            in FRAMES, SCAN, 0xDB, 0xDD -> body

            // JFIF and Adobe say how to read the colors, APP2 may hold the ICC profile.
            0xE0 -> body.takeIf { it.startsWith("JFIF\u0000".toByteArray()) && it.size >= JFIF_LENGTH }?.let(::withoutThumbnail)

            0xE2 -> body.takeIf { it.startsWith("ICC_PROFILE\u0000".toByteArray()) }

            0xEE -> body.takeIf { it.startsWith("Adobe".toByteArray()) }

            else -> null
        }

    /** The thumbnail's width and height come last before it. */
    private fun withoutThumbnail(body: ByteArray): ByteArray = body.copyOf(JFIF_LENGTH).also { it.fill(0, JFIF_LENGTH - 2) }

    /** Copies compressed data up to the next marker that is not a restart. */
    private fun scanData() {
        val start = at
        while (bytes.u8(at) != FILL || bytes.u8(at + 1) in IN_SCAN) at++
        out.write(bytes, start, at - start)
    }

    private fun ByteArrayOutputStream.marker(marker: Int) {
        write(FILL)
        write(marker)
    }

    private companion object {
        const val FILL = 0xFF
        const val START = 0xD8
        const val END = 0xD9
        const val SCAN = 0xDA
        const val JFIF_LENGTH = 14
        val FRAMES = 0xC0..0xCF
        val NOT_FRAMES = setOf(0xC4, 0xC8, 0xCC)

        /** What may follow 0xFF inside a scan: a stuffed zero, a restart, a fill byte. */
        val IN_SCAN = (0xD0..0xD7).toSet() + setOf(0, FILL)
    }
}

private class WebpCleaner(
    private val bytes: ByteArray,
) {
    private val chunks = ByteArrayOutputStream(bytes.size)
    private var sized = false

    fun clean(): ByteArray {
        var at = 12
        while (at < bytes.size) {
            val length = bytes.littleEndian(at + 4, 4)
            // Chunks are padded to an even length.
            val end = at + HEADER.toLong() + length + length % 2
            if (length < 0 || end > bytes.size) damaged()
            chunk(at, length)
            at = end.toInt()
        }
        if (!sized) damaged()
        val out = ByteArrayOutputStream(chunks.size() + 12)
        out.write("RIFF".toByteArray())
        out.littleEndian32(chunks.size() + 4)
        out.write("WEBP".toByteArray())
        chunks.writeTo(out)
        return out.toByteArray()
    }

    private fun chunk(
        at: Int,
        length: Int,
    ) {
        val body = bytes.copyOfRange(at + HEADER, at + HEADER + length)
        when (String(bytes, at, 4, Charsets.ISO_8859_1)) {
            "VP8X" -> {
                if (length != VP8X_LENGTH) damaged()
                checkSize(body.littleEndian(4, 3) + 1, body.littleEndian(7, 3) + 1)
                body[0] = (body.u8(0) and KEPT_FLAGS).toByte()
            }

            "VP8 " -> {
                if (!body.startsWith(byteArrayOf(0x9D.toByte(), 0x01, 0x2A), 3)) damaged()
                // The two high bits are a scaling hint.
                checkSize(body.littleEndian(6, 2) and SIDE_BITS, body.littleEndian(8, 2) and SIDE_BITS)
                sized = true
            }

            "VP8L" -> {
                if (body.u8(0) != 0x2F) damaged()
                val bits = body.littleEndian(1, 4)
                checkSize((bits and SIDE_BITS) + 1, ((bits shr 14) and SIDE_BITS) + 1)
                sized = true
            }

            "ANIM", "ANMF" -> {
                refuse("the photo must not move")
            }

            "ALPH", "ICCP" -> {
                Unit
            }

            else -> {
                return
            }
        }
        chunks.write(bytes, at, HEADER)
        chunks.write(body)
        if (length % 2 == 1) chunks.write(0)
    }

    private fun ByteArrayOutputStream.littleEndian32(value: Int) = repeat(4) { write(value shr (8 * it)) }

    private companion object {
        const val HEADER = 8
        const val VP8X_LENGTH = 10

        /** Alpha and ICC profile, the flags whose chunks are kept. */
        const val KEPT_FLAGS = 0x30
        const val SIDE_BITS = 0x3FFF
    }
}
