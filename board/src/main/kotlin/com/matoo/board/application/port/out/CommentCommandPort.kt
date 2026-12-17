package com.matoo.board.application.port.out

import com.matoo.board.domain.model.Comment
import com.matoo.core.constant.IdType
import com.matoo.core.port.CommandPort

interface CommentCommandPort : CommandPort<Comment> {
    /** Soft-deletes a live comment; false when there was none. */
    fun deleteById(id: IdType): Boolean

    fun deleteByPostId(id: IdType)
}
