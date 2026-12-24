package com.matoo.core.storage

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.web.util.UriUtils
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.PutObjectRequest
import software.amazon.awssdk.services.s3.model.S3Exception
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest
import java.nio.charset.StandardCharsets
import java.time.Duration

/** S3 (or an S3-compatible store) for one bucket: put, presigned PUT, ranged head read, delete. */
class S3StorageClient(
    private val s3Client: S3Client,
    private val s3Presigner: S3Presigner,
    private val bucketName: String,
    private val publicBaseUrl: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    fun publicUrl(key: String): String = "$publicBaseUrl/${UriUtils.encodePath(key, StandardCharsets.UTF_8)}"

    suspend fun putObject(
        key: String,
        contentType: String,
        bytes: ByteArray,
    ) {
        val request =
            PutObjectRequest
                .builder()
                .bucket(bucketName)
                .key(key)
                .contentType(contentType)
                .contentDisposition(CONTENT_DISPOSITION)
                .cacheControl(PUT_CACHE_CONTROL)
                .overrideConfiguration { it.apiCallTimeout(PUT_TIMEOUT).apiCallAttemptTimeout(PUT_TIMEOUT) }
                .build()
        withContext(ioDispatcher) { s3Client.putObject(request, RequestBody.fromBytes(bytes)) }
    }

    suspend fun deleteObject(key: String) {
        val request =
            DeleteObjectRequest
                .builder()
                .bucket(bucketName)
                .key(key)
                .build()
        withContext(ioDispatcher) { s3Client.deleteObject(request) }
    }

    suspend fun readHead(
        key: String,
        length: Int,
    ): StoredObjectHead? {
        val request =
            GetObjectRequest
                .builder()
                .bucket(bucketName)
                .key(key)
                .range("bytes=0-${length - 1}")
                .build()
        return withContext(ioDispatcher) {
            try {
                s3Client.getObject(request).use { stream ->
                    val size =
                        stream
                            .response()
                            .contentRange()
                            ?.substringAfterLast('/')
                            ?.toLongOrNull()
                    StoredObjectHead(
                        size = size ?: stream.response().contentLength(),
                        prefix = stream.readNBytes(length),
                        contentType = stream.response().contentType(),
                    )
                }
            } catch (e: S3Exception) {
                if (e.statusCode() != HTTP_NOT_FOUND) throw e
                null
            }
        }
    }

    /** A PUT URL signed for this key, type and length; the client must send the same Content-Type. */
    fun presignPutObject(
        key: String,
        contentType: String,
        size: Long,
    ): PresignedPut {
        val putReq =
            PutObjectRequest
                .builder()
                .bucket(bucketName)
                .key(key)
                .contentType(contentType)
                .contentLength(size)
                .contentDisposition(CONTENT_DISPOSITION)
                .ifNoneMatch("*")
                .build()
        val presignReq =
            PutObjectPresignRequest
                .builder()
                .signatureDuration(PRESIGN_EXPIRY)
                .putObjectRequest(putReq)
                .build()
        val presigned = s3Presigner.presignPutObject(presignReq)
        return PresignedPut(uploadUrl = presigned.url().toString(), expiresIn = PRESIGN_EXPIRY.seconds)
    }

    data class PresignedPut(
        val uploadUrl: String,
        val expiresIn: Long,
    )

    companion object {
        /** Served with every uploaded object, so an uploader cannot pick a download name. */
        const val CONTENT_DISPOSITION = "inline"
        private const val HTTP_NOT_FOUND = 404
        private val PRESIGN_EXPIRY: Duration = Duration.ofMinutes(5)
    }
}
