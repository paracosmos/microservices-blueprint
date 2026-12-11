package com.matoo.board.application.port.out

import com.matoo.board.domain.model.Comment
import com.matoo.core.port.QueryPort

/** Command side: loads a comment of the write model by id; views come from [PostReadPort]. */
interface CommentLoadPort : QueryPort<Comment>
