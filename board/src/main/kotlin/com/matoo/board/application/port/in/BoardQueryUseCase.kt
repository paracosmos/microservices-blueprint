package com.matoo.board.application.port.`in`

import com.matoo.board.application.model.PostSummary
import com.matoo.board.application.model.PostWithComments
import com.matoo.core.support.query.DateRange

interface BoardQueryUseCase {
    suspend fun getPostList(
        limit: Int,
        offset: Long,
        createdAt: DateRange? = null,
    ): List<PostSummary>

    suspend fun getPostWithComments(postId: String): PostWithComments
}
