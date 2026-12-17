package com.matoo.board.application.model

/** What posts can be sorted by. */
enum class PostSort {
    CREATED_AT,
    ;

    companion object {
        /** The names clients use. */
        val FIELDS = mapOf("createdAt" to CREATED_AT)
    }
}
