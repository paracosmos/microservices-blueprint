package com.matoo.board.application.port.out.file

import com.matoo.board.application.model.StoredObjectHead
import com.matoo.board.application.model.UploadInstructions
import com.matoo.board.domain.model.StorageProvider

/** Object storage for uploaded files; the client uploads the bytes itself with [signUpload]. */
interface FileStoragePort {
    /** False while file storage is off; every call to the store then fails. */
    val enabled: Boolean get() = true

    fun provider(): StorageProvider

    /** Removes the object; removing a missing object is not an error. */
    suspend fun delete(key: String)

    /** Size and first [length] bytes of the object, or null when it does not exist. */
    suspend fun readHead(
        key: String,
        length: Int,
    ): StoredObjectHead?

    fun publicUrl(key: String): String

    suspend fun signUpload(
        key: String,
        contentType: String,
        size: Long,
    ): UploadInstructions
}
