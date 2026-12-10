package com.matoo.board.adapter.out.storage

import com.matoo.board.adapter.out.client.SupabaseStorageClient
import com.matoo.board.application.model.StoredFile
import com.matoo.board.application.model.StoredObjectHead
import com.matoo.board.application.model.UploadInstructions
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.StorageProvider
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.io.InputStream
import java.time.Duration

@Component
@ConditionalOnProperty(prefix = "storage", name = ["provider"], havingValue = "SUPABASE", matchIfMissing = false)
class SupabaseStorageAdapter(
    private val supabaseStorageClient: SupabaseStorageClient,
) : FileStoragePort {
    override fun provider(): StorageProvider = StorageProvider.SUPABASE

    override suspend fun upload(
        key: String,
        inputStream: InputStream,
        contentType: String,
    ): StoredFile {
        supabaseStorageClient.putObject(key, inputStream, contentType)
        return StoredFile(key = key, url = supabaseStorageClient.publicUrl(key))
    }

    override suspend fun download(key: String): ByteArray = supabaseStorageClient.getObjectBytes(key)

    override suspend fun delete(key: String) {
        supabaseStorageClient.deleteObject(key)
    }

    override suspend fun exists(key: String): Boolean = supabaseStorageClient.objectExists(key)

    override suspend fun readHead(
        key: String,
        length: Int,
    ): StoredObjectHead? = supabaseStorageClient.readHead(key, length)

    override fun publicUrl(key: String): String = supabaseStorageClient.publicUrl(key)

    override suspend fun signUpload(
        key: String,
        contentType: String,
        size: Long,
    ): UploadInstructions {
        val expiresInSec = Duration.ofHours(2).seconds
        val signed =
            supabaseStorageClient.createSignedUploadUrl(
                key = key,
                upsert = false,
            )
        return UploadInstructions(
            provider = StorageProvider.SUPABASE,
            method = "PUT",
            uploadUrl = signed.url,
            headers =
                mapOf(
                    // A Supabase signed upload usually only needs the Content-Type to match.
                    // (Unlike an S3 presign, it does not tend to bind content-length as a signed header.)
                    "Content-Type" to contentType,
                ),
            key = key,
            url = supabaseStorageClient.publicUrl(key),
            expiresInSec = expiresInSec,
            token = signed.token,
        )
    }
}
