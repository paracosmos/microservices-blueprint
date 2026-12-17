package com.matoo.board.testsupport

import com.matoo.board.application.model.StoredObjectHead
import com.matoo.board.application.model.UploadInstructions
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.StorageProvider

/** A store that records deletions, or fails every call with [failure]. */
class FakeFileStorage(
    private val failure: Exception? = null,
) : FileStoragePort {
    val deleted = mutableListOf<String>()

    override fun provider() = StorageProvider.S3

    override suspend fun delete(key: String) {
        failure?.let { throw it }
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
