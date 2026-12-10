package com.matoo.board.application.model

/** An uploaded file as its owner sees it. */
data class FileInfo(
    val fileId: String,
    val fileName: String?,
    val mimeType: String?,
    val size: Long?,
    val url: String,
)
