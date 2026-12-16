package com.matoo.board.application.model

/** A member snapshot that can never be stored; retrying does not help. */
class InvalidSnapshotException(
    message: String,
) : RuntimeException(message)
