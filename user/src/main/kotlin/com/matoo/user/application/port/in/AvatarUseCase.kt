package com.matoo.user.application.port.`in`

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.AvatarView

/** The photo a member uploads. */
interface AvatarUseCase {
    /** Checks and cleans the image, then stores it in place of an earlier upload. */
    suspend fun upload(
        userId: IdType,
        image: ByteArray,
    ): AvatarView

    /** Deletes the upload, if any; a provider's photo shows again. */
    suspend fun remove(userId: IdType)

    /** Deletes the files of purged members; one that cannot be deleted is tried again by the next run. */
    suspend fun sweep()
}
