package com.matoo.board.application.port.out

import com.matoo.board.domain.model.Comment
import com.matoo.core.port.QueryPort

/** Command side: loads the comment a command acts on; a deleted one is missing. */
interface CommentLoadPort : QueryPort<Comment>
