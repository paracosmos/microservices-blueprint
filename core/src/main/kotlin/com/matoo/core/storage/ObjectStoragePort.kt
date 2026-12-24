package com.matoo.core.storage

/** The service's object storage, one bucket. A client uploads large files itself with [signUpload]. */
interface ObjectStoragePort {
    /** False while file storage is off; every call to the store then fails. */
    val enabled: Boolean get() = true

    fun provider(): StorageProvider

    /** Stores [bytes] under [key], over an object already there; gives up before a waiting client does. */
    suspend fun put(
        key: String,
        contentType: String,
        bytes: ByteArray,
    )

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
