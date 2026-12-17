package com.matoo.board.application.model

import com.matoo.core.support.query.DateRange
import java.time.Instant

/** A deleted file counts as deleted, also while the sweep has yet to remove its object once more. */
enum class FileState(
    val value: String,
) {
    PENDING("pending"),
    ACTIVE("active"),
    DELETED("deleted"),
}

/** Any file as administrators list it; old rows lack the nullable fields. */
data class AdminFile(
    val id: String,
    val ownerId: String?,
    val fileName: String?,
    val mimeType: String?,
    val size: Long?,
    val storageKey: String,
    /** Waiting for the upload to be confirmed, or for the sweep. */
    val pending: Boolean,
    val createdAt: Instant?,
    val deletedAt: Instant? = null,
    /** Null for a deleted file and while storage is off. */
    val url: String? = null,
) {
    val state: FileState =
        when {
            deletedAt != null -> FileState.DELETED
            pending -> FileState.PENDING
            else -> FileState.ACTIVE
        }
}

/** Which files to list; null matches all. */
data class FileFilter(
    val state: FileState? = null,
    val ownerId: String? = null,
    val period: DateRange = DateRange.ALL,
)

enum class FileSort {
    CREATED_AT,
    ;

    companion object {
        /** The names clients use. */
        val FIELDS = mapOf("createdAt" to CREATED_AT)
    }
}
