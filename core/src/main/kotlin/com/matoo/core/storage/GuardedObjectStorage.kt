package com.matoo.core.storage

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

/** SERVICE_UNAVAILABLE for every call while storage is off, and for a store that fails or does not answer. */
class GuardedObjectStorage(
    private val store: ObjectStoragePort,
    override val enabled: Boolean,
) : ObjectStoragePort by store {
    private val logger = LoggerFactory.getLogger(javaClass)

    override suspend fun put(
        key: String,
        contentType: String,
        bytes: ByteArray,
    ) = guarded { store.put(key, contentType, bytes) }

    override suspend fun delete(key: String) = guarded { store.delete(key) }

    override suspend fun readHead(
        key: String,
        length: Int,
    ): StoredObjectHead? = guarded { store.readHead(key, length) }

    override suspend fun signUpload(
        key: String,
        contentType: String,
        size: Long,
    ): UploadInstructions = guarded { store.signUpload(key, contentType, size) }

    @Suppress("TooGenericExceptionCaught") // Each store's client has exceptions of its own.
    private suspend fun <T> guarded(call: suspend () -> T): T {
        requireStatus(enabled, ErrorCode.SERVICE_UNAVAILABLE) { "file storage is off" }
        return try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("file storage failed", e)
            throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "file storage is unavailable", e)
        }
    }
}
