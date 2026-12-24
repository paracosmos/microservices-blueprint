package com.matoo.core.storage

/** The sign endpoint's answer: a path relative to /storage/v1 that carries the upload token. */
data class SignedUploadResponse(
    val url: String,
)
