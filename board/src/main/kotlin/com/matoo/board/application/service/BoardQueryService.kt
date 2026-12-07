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
    // 리스트: QueryDSL 집계 쿼리(게시글 + 댓글 수)
    override suspend fun getPostList(
        limit: Int,
        offset: Long,
        createdAt: DateRange?,
    ): List<PostSummary> = txExecutor.readTx { postReadPort.findSummaries(limit, offset, createdAt) }

    // 상세: 게시글 + 댓글 projection (readTx 읽기 트랜잭션 안에서 2개 쿼리를 일관되게 실행)
    override suspend fun getPostWithComments(postId: String): PostWithComments =
        txExecutor.readTx { postReadPort.findDetail(postId) }.orNotFound()
}
