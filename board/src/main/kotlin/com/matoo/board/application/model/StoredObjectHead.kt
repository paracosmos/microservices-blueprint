package com.matoo.board.application.model

/** The stored object's total size and its first bytes, read without downloading the whole object. */
class StoredObjectHead(
    val size: Long,
    val prefix: ByteArray,
)
