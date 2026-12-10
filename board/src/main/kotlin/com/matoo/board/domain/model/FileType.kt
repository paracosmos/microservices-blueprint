package com.matoo.board.domain.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/**
 * File types the board accepts, recognized by their leading bytes, never by the client's Content-Type or name
 * (OWASP File Upload Cheat Sheet).
 */
@Suppress("MagicNumber")
enum class FileType(
    val mimeType: String,
    val extension: String,
    private val matches: (ByteArray) -> Boolean,
) {
    PNG("image/png", "png", startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)),
    JPEG("image/jpeg", "jpg", startsWith(0xFF, 0xD8, 0xFF)),
    GIF("image/gif", "gif", startsWith(0x47, 0x49, 0x46, 0x38)),
    WEBP("image/webp", "webp", { startsWith(0x52, 0x49, 0x46, 0x46)(it) && at(8, 0x57, 0x45, 0x42, 0x50)(it) }),
    PDF("application/pdf", "pdf", startsWith(0x25, 0x50, 0x44, 0x46, 0x2D)),
    ;

    companion object {
        /** Leading bytes that are enough to tell every accepted type apart. */
        const val SIGNATURE_LENGTH = 12

        /** The type the content really has, or 415 when it is not an accepted one. */
        fun detect(content: ByteArray): FileType = entries.firstOrNull { it.matches(content) } ?: unsupported()

        /** The accepted type a client declares for a direct upload, or 415. */
        fun declared(mimeType: String): FileType =
            entries.firstOrNull { it.mimeType.equals(mimeType.substringBefore(';').trim(), ignoreCase = true) }
                ?: unsupported()

        private fun unsupported(): Nothing = throw DomainException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "Unsupported Media Type")
    }
}

private fun startsWith(vararg signature: Int): (ByteArray) -> Boolean = at(0, *signature)

private fun at(
    offset: Int,
    vararg signature: Int,
): (ByteArray) -> Boolean =
    { content ->
        content.size >= offset + signature.size &&
            signature.indices.all { content[offset + it] == signature[it].toByte() }
    }
