package com.matoo.board.application.model

import java.time.Instant

/**
 * Query side: a post as shown to readers, read without the domain model. [authorNickname] and
 * [authorAvatarUrl] are null when the author withdrew, was purged, or is not known to board yet (the author copy is eventually consistent).
 */
data class PostView(
    val id: String,
    val authorId: String,
    val authorNickname: String?,
    val authorAvatarUrl: String?,
    val title: String,
    /** The post as written (Markdown). */
    val content: String,
    val createdAt: Instant,
    /** Members who like the post. */
    val likeCount: Long,
)

/** Query side: a comment as shown to readers; the author as in [PostView]. */
data class CommentView(
    val id: String,
    val postId: String,
    val authorId: String,
    val authorNickname: String?,
    val authorAvatarUrl: String?,
    val body: String,
    val createdAt: Instant,
)
