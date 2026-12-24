package com.matoo.user.support

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.OrphanedPhoto
import com.matoo.user.application.port.out.UploadedPhotoPort

/** Uploads in memory; those of [purged] members count as orphaned. */
class FakeUploadedPhotos(
    private val purged: Set<IdType> = emptySet(),
) : UploadedPhotoPort {
    /** Address and whether it is shown, by member. */
    val rows = sortedMapOf<IdType, Pair<String, Boolean>>()

    override fun shown(userId: IdType): String? = rows[userId]?.takeIf { it.second }?.first

    override fun find(userId: IdType): String? = rows[userId]?.first

    override fun begin(
        userId: IdType,
        url: String,
    ) {
        rows[userId] = url to false
    }

    override fun finish(
        userId: IdType,
        url: String,
    ) {
        rows[userId] = url to true
    }

    override fun hide(userId: IdType) {
        rows.computeIfPresent(userId) { _, row -> row.first to false }
    }

    override fun forget(userId: IdType) {
        rows -= userId
    }

    override fun orphaned(
        after: IdType?,
        limit: Int,
    ): List<OrphanedPhoto> =
        rows.entries
            .filter { it.key in purged && it.key > after.orEmpty() }
            .take(limit)
            .map { OrphanedPhoto(it.key, it.value.first) }
}
