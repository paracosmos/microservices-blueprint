package com.matoo.board.application.port.out

import com.matoo.board.domain.model.Post
import com.matoo.core.port.QueryPort

/** Command side: loads the post a command acts on (the write model), not a view; views come from [PostReadPort]. */
interface PostLoadPort : QueryPort<Post>
