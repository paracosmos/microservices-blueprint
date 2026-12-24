package com.matoo.core.testsupport

import com.matoo.core.storage.ObjectStoragePort
import com.matoo.core.storage.StorageProvider
import com.matoo.core.storage.StoredObjectHead
import com.matoo.core.storage.UploadInstructions

/** A store in memory that records deletions; with a [failure] every call fails with it. */
class FakeObjectStorage(
    var failure: Exception? = null,
) : ObjectStoragePort {
    val deleted = mutableListOf<String>()

    /** Content type and bytes by key. */
    val stored = mutableMapOf<String, Pair<String, ByteArray>>()

    override fun provider() = StorageProvider.S3

    /** Stores the object also when it fails, as after a lost answer. */
    override suspend fun put(
        key: String,
        contentType: String,
        bytes: ByteArray,
    ) {
        stored[key] = contentType to bytes
        failure?.let { throw it }
    }

    override suspend fun delete(key: String) {
        failure?.let { throw it }
        stored -= key
        deleted += key
    }

    override suspend fun readHead(
        key: String,
        length: Int,
    ): StoredObjectHead? {
        failure?.let { throw it }
        return null
    }

    override fun publicUrl(key: String) = "https://files.example/$key"

    override suspend fun signUpload(
        key: String,
        contentType: String,
        size: Long,
    ): UploadInstructions {
        failure?.let { throw it }
        return UploadInstructions("PUT", publicUrl(key), emptyMap(), 60)
    }
}
