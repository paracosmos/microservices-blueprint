package com.matoo.board.domain.model

import com.matoo.core.storage.StorageProvider
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import java.time.Duration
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

        // Longer than the longest signed upload URL (2 hours), so no upload can land after the sweep.
        private val PENDING_TTL: Duration = Duration.ofHours(3)

        /** A file created after this time may still receive its upload. */
        fun uploadableSince(now: Instant): Instant = now.minus(PENDING_TTL)

        fun requireWithinSizeLimit(size: Long) {
            if (size > MAX_BYTES) throw DomainException(ErrorCode.PAYLOAD_TOO_LARGE, "Payload Too Large")
        }
    }

    /** A file without an owner belongs to no one (deny by default). */
    fun isOwnedBy(userId: String): Boolean = this.userId != null && this.userId == userId

    fun activate(): File = copy(status = FileStatus.ACTIVE)
}
