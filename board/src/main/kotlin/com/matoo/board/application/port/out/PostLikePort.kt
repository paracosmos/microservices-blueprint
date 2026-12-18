package com.matoo.board.application.port.out

import com.matoo.core.constant.IdType

/**
 * Command side: likes and each post's like count, changed by one in the caller's transaction. A call that waited
 * too long for the post row throws [PostBusyException]; an id no post has throws NOT_FOUND.
 */
interface PostLikePort {
    /** Bounds the wait for the post row's lock for the rest of the transaction; call it first. */
    fun limitLockWait()

    /** Adds the like unless it is there; whether it added it. */
    fun add(
        postId: IdType,
        userId: IdType,
    ): Boolean

    /** Removes the like; whether there was one. */
    fun remove(
        postId: IdType,
        userId: IdType,
    ): Boolean

    /** Counts one more like on a visible post; false for a hidden or deleted one. */
    fun countUp(postId: IdType): Boolean

    /** Counts one like less, also on a hidden or deleted post. */
    fun countDown(postId: IdType)

    /** Whether the post is neither deleted nor hidden. */
    fun isVisible(postId: IdType): Boolean

    /** The posts [userId] likes, in id order. */
    fun likedBy(userId: IdType): List<IdType>
}

/** The post row stayed locked past the wait limit; the caller may retry shortly. */
class PostBusyException(
    cause: Throwable? = null,
) : RuntimeException("the post is busy", cause)
