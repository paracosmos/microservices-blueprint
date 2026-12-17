package com.matoo.board.application.service

import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.stereotype.Service

/** Query side of board (CQRS): reads views through [PostReadPort] without loading the domain model. */
@Service
class BoardQueryService(
    private val postReadPort: PostReadPort,
    private val txExecutor: TxExecutor,
) : BoardQueryUseCase {
    override suspend fun listPosts(
        page: PageQuery,
        createdAt: DateRange,
        sort: Sort<PostSort>,
    ): Page<PostView> = txExecutor.readTx { Page(postReadPort.findPosts(page, createdAt, sort), page, postReadPort.countPosts(createdAt)) }

    override suspend fun getPost(postId: String): PostView = txExecutor.readTx { postReadPort.findPost(postId) }.orNotFound()

    override suspend fun getComment(commentId: String): CommentView = txExecutor.readTx { postReadPort.findComment(commentId) }.orNotFound()

    override suspend fun listComments(
        postId: String,
        page: PageQuery,
        sort: Sort<CommentSort>,
    ): Page<CommentView> =
        txExecutor.readTx {
            if (!postReadPort.postExists(postId)) throw DomainException(ErrorCode.NOT_FOUND, "Not Found")
            Page(postReadPort.findComments(postId, page, sort), page, postReadPort.countComments(postId))
        }
}
