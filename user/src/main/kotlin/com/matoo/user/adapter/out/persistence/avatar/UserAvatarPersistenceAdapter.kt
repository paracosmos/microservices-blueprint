package com.matoo.user.adapter.out.persistence.avatar

import com.matoo.core.constant.IdType
import com.matoo.user.adapter.out.persistence.user.MemberEventRecorder
import com.matoo.user.application.model.OrphanedPhoto
import com.matoo.user.application.port.out.UploadedPhotoPort
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class UserAvatarPersistenceAdapter(
    private val avatars: UserAvatarJpaRepository,
    private val memberEvents: MemberEventRecorder,
) : UploadedPhotoPort {
    override fun shown(userId: IdType): String? = avatars.findByIdOrNull(userId)?.takeIf { it.ready }?.url

    override fun find(userId: IdType): String? = avatars.findByIdOrNull(userId)?.url

    override fun begin(
        userId: IdType,
        url: String,
    ) {
        val now = Instant.now()
        avatars.save(UserAvatarEntity(userId, url, ready = false, createdAt = now, updatedAt = now))
    }

    override fun finish(
        userId: IdType,
        url: String,
    ) {
        val finished = memberEvents.recordingPhoto(userId) { avatars.finish(userId, url, Instant.now()) }
        check(finished == 1) { "no upload was begun" }
    }

    override fun hide(userId: IdType) {
        memberEvents.recordingPhoto(userId) { avatars.hide(userId, Instant.now()) }
    }

    override fun forget(userId: IdType) = avatars.deleteById(userId)

    override fun orphaned(
        after: IdType?,
        limit: Int,
    ): List<OrphanedPhoto> = avatars.orphaned(after.orEmpty(), limit).map { OrphanedPhoto(it.userId, it.url) }
}
