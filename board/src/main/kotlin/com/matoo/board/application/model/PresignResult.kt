package com.matoo.board.application.model

/** A pending file and how to upload it; [url] is where the file is served once the callback accepts it. */
data class PresignResult(
    val fileId: String,
    val uploadUrl: String,
    val method: String,
    val headers: Map<String, String>,
    val expiresIn: Long,
    val url: String,
)
