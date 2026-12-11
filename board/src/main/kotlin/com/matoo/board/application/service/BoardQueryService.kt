package com.matoo.board.application.service

import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.Page
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.stereotype.Service

/** Query side of board (CQRS): reads views through [PostReadPort] without loading the domain model. */
@Service
class BoardQueryService(
    private val postReadPort: PostReadPort,
    private val txExecutor: TxExecutor,
) : BoardQueryUseCase {
    override suspend fun listPosts(
        page: Int,
        size: Int,
        createdAt: DateRange?,
    ): Page<PostView> {
        val limit = Page.sizeFor(page, size)
        return txExecutor.readTx {
            Page(
                items = postReadPort.findPosts(limit, page.toLong() * limit, createdAt),
                page = page,
                size = limit,
                totalElements = postReadPort.countPosts(createdAt),
            )
        }
    }

    override suspend fun getPost(postId: String): PostView = txExecutor.readTx { postReadPort.findPost(postId) }.orNotFound()

    override suspend fun getComment(commentId: String): CommentView = txExecutor.readTx { postReadPort.findComment(commentId) }.orNotFound()

    override suspend fun listComments(
        postId: String,
        page: Int,
        size: Int,
    ): Page<CommentView> {
        val limit = Page.sizeFor(page, size)
        return txExecutor.readTx {
            if (!postReadPort.postExists(postId)) throw DomainException(ErrorCode.NOT_FOUND, "Not Found")
            Page(
                items = postReadPort.findComments(postId, limit, page.toLong() * limit),
                page = page,
                size = limit,
                totalElements = postReadPort.countComments(postId),
            )
        }
    }
}
