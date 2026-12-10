package com.matoo.board.adapter.out.storage

import com.matoo.board.adapter.out.client.SupabaseStorageClient
import com.matoo.board.application.model.StoredObjectHead
import com.matoo.board.application.model.UploadInstructions
import com.matoo.board.application.port.out.file.FileStoragePort
import com.matoo.board.domain.model.StorageProvider

/** File storage on Supabase Storage; StorageConfig builds it when the provider is supabase. */
class SupabaseStorageAdapter(
    private val client: SupabaseStorageClient,
) : FileStoragePort {
    override fun provider(): StorageProvider = StorageProvider.SUPABASE

    override suspend fun delete(key: String) = client.deleteObject(key)

    override suspend fun readHead(
        key: String,
        length: Int,
    ): StoredObjectHead? = client.readHead(key, length)

    override fun publicUrl(key: String): String = client.publicUrl(key)

    // Supabase signs the path only; the callback checks the stored type and size.
    override suspend fun signUpload(
        key: String,
        contentType: String,
        size: Long,
    ): UploadInstructions =
        UploadInstructions(
            method = "PUT",
            uploadUrl = client.createSignedUploadUrl(key),
            headers = mapOf("Content-Type" to contentType),
            expiresIn = SIGNED_UPLOAD_TTL_SECS,
        )

    private companion object {
        // Supabase signed upload URLs are valid for two hours.
        const val SIGNED_UPLOAD_TTL_SECS = 7200L
    }
}
