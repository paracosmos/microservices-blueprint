package com.matoo.board.application.model

/** The stored object's total size, its stored Content-Type and its first bytes, read without downloading it whole. */
class StoredObjectHead(
    val size: Long,
    val prefix: ByteArray,
    val contentType: String? = null,
)
