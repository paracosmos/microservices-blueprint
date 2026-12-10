package com.matoo.board.adapter.out.storage

import com.matoo.board.adapter.out.client.S3StorageClient
import com.matoo.board.application.model.StoredObjectHead
import com.matoo.board.application.model.UploadInstructions
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.StorageProvider

/** File storage on S3 or an S3-compatible store; StorageConfig builds it when the provider is s3. */
class S3StorageAdapter(
    private val client: S3StorageClient,
) : FileStoragePort {
    override fun provider() = StorageProvider.S3

    override suspend fun delete(key: String) = client.deleteObject(key)

    override suspend fun readHead(
        key: String,
        length: Int,
    ): StoredObjectHead? = client.readHead(key, length)

    override fun publicUrl(key: String): String = client.publicUrl(key)

    override suspend fun signUpload(
        key: String,
        contentType: String,
        size: Long,
    ): UploadInstructions {
        val presigned = client.presignPutObject(key, contentType, size)
        return UploadInstructions(
            method = "PUT",
            uploadUrl = presigned.uploadUrl,
            // Signed into the URL: the client must send them as given, and cannot replace an existing object.
            headers =
                mapOf(
                    "Content-Type" to contentType,
                    "Content-Disposition" to S3StorageClient.CONTENT_DISPOSITION,
                    "If-None-Match" to "*",
                ),
            expiresIn = presigned.expiresIn,
        )
    }
}
