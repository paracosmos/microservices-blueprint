package com.matoo.board.application.service

import com.matoo.board.application.model.Page
import com.matoo.board.application.port.`in`.BoardQueryUseCase
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.stereotype.Service

@Service
class BoardQueryService(
    private val postReadPort: PostReadPort,
    private val txExecutor: TxExecutor,
) : BoardQueryUseCase {
    // Rows and total come from one read transaction, so they agree.
    override suspend fun listPosts(
        page: Int,
        size: Int,
        createdAt: DateRange?,
    ): Page<Post> {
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

    override suspend fun getPost(postId: String): Post = txExecutor.readTx { postReadPort.findPost(postId) }.orNotFound()

    override suspend fun listComments(
        postId: String,
        page: Int,
        size: Int,
    ): Page<Comment> {
        val limit = Page.sizeFor(page, size)
        return txExecutor.readTx {
            postReadPort.findPost(postId).orNotFound()
            Page(
                items = postReadPort.findComments(postId, limit, page.toLong() * limit),
                page = page,
                size = limit,
                totalElements = postReadPort.countComments(postId),
            )
        }
    }
}
