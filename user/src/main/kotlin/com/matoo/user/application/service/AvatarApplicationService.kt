package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.storage.ObjectStoragePort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.exception.requireStatus
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.AvatarView
import com.matoo.user.application.model.Photo
import com.matoo.user.application.port.`in`.AvatarUseCase
import com.matoo.user.application.port.out.UploadedPhotoPort
import com.matoo.user.application.port.out.UserQueryPort
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.net.URI
import java.util.UUID

@Service
class AvatarApplicationService(
    private val users: UserQueryPort,
    private val photos: UploadedPhotoPort,
    private val store: ObjectStoragePort,
    private val changes: MemberChangeLock,
    private val txExecutor: TxExecutor,
) : AvatarUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    override suspend fun upload(
        userId: IdType,
        image: ByteArray,
    ): AvatarView {
        val photo = Photo.parse(image)
        return toTheEnd(userId) {
            requireStorage()
            // One key a member: a new photo replaces the file, and a failed upload is taken up again.
            val key = txExecutor.readTx { photos.find(userId) }?.let(::photoKey) ?: begin(userId)
            store.put(key, photo.contentType, photo.bytes)
            // The version makes caches in front of the store fetch the new file.
            val url = "${store.publicUrl(key)}?v=${System.currentTimeMillis()}"
            txExecutor.tx { photos.finish(userId, url) }
            log.info("member uploaded a photo: userId={}", userId)
            AvatarView(url, AvatarView.UPLOAD)
        }
    }

    override suspend fun remove(userId: IdType) =
        toTheEnd(userId) {
            val url = txExecutor.readTx { photos.find(userId) } ?: return@toTheEnd
            requireStorage()
            txExecutor.tx { photos.hide(userId) }
            deleteFile(url)
            txExecutor.tx { photos.forget(userId) }
            log.info("member removed the uploaded photo: userId={}", userId)
        }

    override suspend fun sweep() {
        var after: IdType? = null
        var left = 0
        var failedInARow = 0
        var error: DomainException? = null
        do {
            val page = txExecutor.readTx { photos.orphaned(after, SWEEP_BATCH) }
            for (photo in page) {
                if (failedInARow == SWEEP_FAILURES) break
                val failure = sweepOne(photo.userId, photo.url)
                if (failure == null) {
                    failedInARow = 0
                } else {
                    failedInARow++
                    left++
                    error = failure
                }
            }
            after = page.lastOrNull()?.userId
        } while (after != null && failedInARow < SWEEP_FAILURES)
        if (error != null) log.error("photos of purged members not deleted; the next run tries again: count={}", left, error)
    }

    /** The reason when the file could not be deleted; its record then stays. */
    private suspend fun sweepOne(
        userId: IdType,
        url: String,
    ): DomainException? {
        try {
            deleteFile(url)
        } catch (e: DomainException) {
            return e
        }
        txExecutor.tx { photos.forget(userId) }
        return null
    }

    /** Runs [change] of an active member under the member's lock, to its end even when the client goes away. */
    private suspend fun <T> toTheEnd(
        userId: IdType,
        change: suspend () -> T,
    ): T =
        withContext(NonCancellable) {
            changes.oneChangeAtATime(userId) {
                val user = txExecutor.readTx { users.findById(userId) }.orNotFound()
                requireStatus(!user.suspended, ErrorCode.FORBIDDEN) { "the account is suspended" }
                change()
            }
        }

    private fun requireStorage() = requireStatus(store.enabled, ErrorCode.SERVICE_UNAVAILABLE) { "photo storage is off" }

    private suspend fun begin(userId: IdType): String {
        val key = KEY_PREFIX + UUID.randomUUID()
        txExecutor.tx { photos.begin(userId, store.publicUrl(key)) }
        return key
    }

    private suspend fun deleteFile(url: String) =
        store.delete(photoKey(url) ?: throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "a photo address without a key"))

    /** The key in the address of an uploaded photo. */
    private fun photoKey(url: String): String? =
        URI(url)
            .path
            .substringAfterLast("/$KEY_PREFIX", "")
            .takeIf { PHOTO_ID.matches(it) }
            ?.let { KEY_PREFIX + it }

    private companion object {
        /** Folder of the uploaded photos in the bucket. */
        const val KEY_PREFIX = "avatars/"

        /** Uploads looked at per step of a sweep. */
        const val SWEEP_BATCH = 100

        /** A sweep stops once this many files in a row could not be deleted. */
        const val SWEEP_FAILURES = 10
        val PHOTO_ID = Regex("[0-9a-f-]{36}")
    }
}
