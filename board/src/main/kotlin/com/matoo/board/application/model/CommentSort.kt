package com.matoo.board.application.model

/** What a post's comments can be sorted by. */
enum class CommentSort {
    CREATED_AT,
    ;

    companion object {
        /** The names clients use. */
        val FIELDS = mapOf("createdAt" to CREATED_AT)
    }
}
