package com.matoo.board.application.service

import com.matoo.board.application.model.PostSummary
import com.matoo.board.application.model.PostWithComments
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.stereotype.Service

@Service
class BoardQueryService(
    private val postReadPort: PostReadPort,
    private val txExecutor: TxExecutor,
) : BoardQueryUseCase {
    // List: QueryDSL aggregate query (posts + comment counts)
    override suspend fun getPostList(
        limit: Int,
        offset: Long,
        createdAt: DateRange?,
    ): List<PostSummary> = txExecutor.readTx { postReadPort.findSummaries(limit, offset, createdAt) }

    // Detail: post + comment projections (two queries run consistently inside a readTx read transaction)
    override suspend fun getPostWithComments(postId: String): PostWithComments =
        txExecutor.readTx { postReadPort.findDetail(postId) }.orNotFound()
}
