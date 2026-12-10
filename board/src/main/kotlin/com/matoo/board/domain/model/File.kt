package com.matoo.board.domain.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import java.time.Instant

data class File(
    val fileId: String,
    val userId: String? = null,
    val relatedId: String? = null,
    val relatedType: RelatedType? = null,
    val storageKey: String,
    val storage: StorageProvider = StorageProvider.S3,
    val fileName: String? = null,
    val mimeType: String? = null,
    val fileSize: Long? = null,
    val status: FileStatus = FileStatus.PENDING,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
) {
    companion object {
        const val MAX_BYTES: Long = 10L * 1024 * 1024 // 10mb

        fun requireWithinSizeLimit(size: Long) {
            if (size > MAX_BYTES) throw DomainException(ErrorCode.PAYLOAD_TOO_LARGE, "Payload Too Large")
        }
    }

    /** Only the owner deletes; a file without an owner is refused to everyone (deny by default). */
    fun assertDeletableBy(userId: String) {
        if (!isReadableBy(userId)) throw DomainException(ErrorCode.FORBIDDEN, "Forbidden")
    }

    fun isReadableBy(userId: String): Boolean = this.userId != null && this.userId == userId

    fun activate(): File = copy(status = FileStatus.ACTIVE)
}
