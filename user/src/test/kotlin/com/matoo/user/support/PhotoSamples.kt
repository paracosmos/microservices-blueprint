package com.matoo.user.support

import java.io.ByteArrayOutputStream

/** Header-only images: enough for the checks, not for a decoder. The same bytes as in the Rust service. */
object PhotoSamples {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun latin(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    private fun concat(vararg parts: ByteArray) = ByteArrayOutputStream().also { out -> parts.forEach(out::writeBytes) }.toByteArray()

    private fun segment(
        marker: Int,
        body: ByteArray,
    ) = concat(bytes(0xFF, marker, (body.size + 2) shr 8, body.size + 2), body)

    /** A progressive JPEG as WebKit writes it, with EXIF, a comment between its scans and bytes after its end. */
    fun jpeg(
        width: Int,
        height: Int,
    ): ByteArray =
        concat(
            bytes(0xFF, 0xD8),
            segment(0xE0, latin("JFIF\u0000\u0001\u0001\u0000\u0000\u0001\u0000\u0001\u0001\u0001THUMB-SECRET")),
            segment(0xE1, latin("Exif\u0000\u0000GPS-SECRET")),
            segment(0xE2, latin("ICC_PROFILE\u0000p")),
            segment(0xF0, latin("UNKNOWN-SECRET")),
            segment(0xC2, bytes(8, height shr 8, height, width shr 8, width, 3)),
            segment(0xDA, bytes(1)),
            bytes(0x11, 0xFF, 0x00, 0x22, 0xFF, 0xD0, 0x33),
            segment(0xFE, latin("COMMENT-SECRET")),
            segment(0xDA, bytes(2)),
            bytes(0x44, 0xFF, 0xD9),
            latin("TRAILER-SECRET"),
        )

    private fun littleEndian(
        value: Int,
        length: Int,
    ) = ByteArray(length) { (value shr (8 * it)).toByte() }

    private fun chunk(
        name: String,
        body: ByteArray,
    ) = concat(latin(name), littleEndian(body.size, 4), body, ByteArray(body.size % 2))

    private fun riff(vararg chunks: ByteArray): ByteArray {
        val body = concat(*chunks)
        return concat(latin("RIFF"), littleEndian(body.size + 4, 4), latin("WEBP"), body)
    }

    private fun vp8x(
        flags: Int,
        side: Int,
        more: String = "",
    ) = chunk("VP8X", concat(bytes(flags, 0, 0, 0), littleEndian(side - 1, 3), littleEndian(side - 1, 3), latin(more)))

    private fun vp8(
        width: Int,
        height: Int,
    ) = chunk("VP8 ", concat(bytes(0, 0, 0, 0x9D, 0x01, 0x2A), littleEndian(width, 2), littleEndian(height, 2), bytes(7)))

    /** The simple form a canvas writes. */
    fun webp(
        width: Int,
        height: Int = width,
    ): ByteArray = riff(vp8(width, height))

    /** The extended form with EXIF and XMP. */
    fun webpWithMetadata(side: Int): ByteArray =
        riff(
            vp8x(0x3C, side),
            chunk("ICCP", latin("p")),
            vp8(side, side),
            chunk("EXIF", latin("GPS-SECRET")),
            chunk("XMP ", latin("XMP-SECRET")),
        )

    /** A header longer than the format has, with something hidden in it. */
    fun webpWithLongHeader(side: Int): ByteArray = riff(vp8x(0, side, more = "SECRET"), vp8(side, side))

    fun losslessWebp(side: Int): ByteArray = riff(chunk("VP8L", concat(bytes(0x2F), littleEndian((side - 1) or ((side - 1) shl 14), 4))))

    fun animatedWebp(side: Int): ByteArray = riff(vp8x(0x02, side), chunk("ANIM", ByteArray(6)))
}
