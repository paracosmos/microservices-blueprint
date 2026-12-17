package com.matoo.board.application.port.out

import com.matoo.board.domain.model.Post
import com.matoo.core.constant.IdType
import com.matoo.core.port.QueryPort

/**
 * Command side: loads the post a command acts on (the write model), not a view; views come from
 * [PostReadPort]. A hidden post is missing here, so its author cannot change it either.
 */
interface PostLoadPort : QueryPort<Post> {
    /** The post, locked until the transaction ends, so an administrator cannot hide or remove it in between. */
    fun lock(id: IdType): Post?

    /** As [lock], but shared: members comment at the same time. */
    fun lockShared(id: IdType): Post?
}
