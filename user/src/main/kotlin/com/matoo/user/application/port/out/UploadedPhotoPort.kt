package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.OrphanedPhoto

/**
 * The records of uploaded photos, one a member. A record is written before its file and deleted after it,
 * so every file can be found from a record. Writes need a transaction.
 */
interface UploadedPhotoPort {
    /** The address of the member's photo, or null without a finished one. */
    fun shown(userId: IdType): String?

    /** The address of the member's upload, finished or not. */
    fun find(userId: IdType): String?

    /** Records an upload whose file is not stored yet; it is not shown. */
    fun begin(
        userId: IdType,
        url: String,
    )

    /** Shows the upload under its new address. */
    fun finish(
        userId: IdType,
        url: String,
    )

    /** Stops showing the upload; its record stays until the file is gone. */
    fun hide(userId: IdType)

    fun forget(userId: IdType)

    /** Up to [limit] uploads of purged members, by member id after [after]. */
    fun orphaned(
        after: IdType?,
        limit: Int,
    ): List<OrphanedPhoto>
}
