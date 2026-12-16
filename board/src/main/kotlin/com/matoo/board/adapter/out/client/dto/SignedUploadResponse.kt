package com.matoo.board.adapter.out.client.dto

/** The sign endpoint's answer: a path relative to /storage/v1 that carries the upload token. */
data class SignedUploadResponse(
    val url: String,
)
