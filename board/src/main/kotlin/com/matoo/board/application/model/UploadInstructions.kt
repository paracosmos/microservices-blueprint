package com.matoo.board.application.model

/** How the client uploads the bytes itself: [method] to [uploadUrl] with [headers], within [expiresIn] seconds. */
data class UploadInstructions(
    val method: String,
    val uploadUrl: String,
    val headers: Map<String, String>,
    val expiresIn: Long,
)
