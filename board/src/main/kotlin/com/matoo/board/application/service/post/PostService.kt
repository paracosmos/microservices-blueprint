package com.matoo.board.application.service.post

import com.matoo.board.application.port.`in`.PostUseCase
import com.matoo.board.application.port.out.CommentCommandPort
import com.matoo.board.application.port.out.MemberPort
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostQueryPort
import com.matoo.board.application.port.out.requireActive
import com.matoo.board.domain.model.Post
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import java.time.Instant

@Service
class PostService(
    @Qualifier("postRepositoryAdapter")
    private val postCommandPort: PostCommandPort,
    @Qualifier("postRepositoryAdapter")
    private val postQueryPort: PostQueryPort,
    private val commentCommandPort: CommentCommandPort,
    private val memberPort: MemberPort,
    private val txExecutor: TxExecutor,
) : PostUseCase {
    override suspend fun create(
        userId: String,
        title: String,
        content: String,
    ): Post {
        val post =
            Post.create(
                postId = CoreUtil.generateId(),
                userId = userId,
                title = title,
                content = content,
                createdAt = Instant.now(),
            )
        memberPort.requireActive(userId)
        return txExecutor.tx { postCommandPort.save(post) }
    }

    override suspend fun update(
        postId: String,
        userId: String,
        title: String,
        content: String,
    ): Post {
        memberPort.requireActive(userId)
        return txExecutor.tx {
            val post = postQueryPort.findById(postId).orNotFound()
            postCommandPort.save(post.editBy(userId, title, content))
        }
    }

    override suspend fun delete(
        postId: String,
        userId: String,
    ): Unit =
        txExecutor.tx {
            // Make the post soft-delete and the cascading cleanup of the same postId's comments atomic in one transaction (no partial
            // commit).
            val post = postQueryPort.findById(postId).orNotFound()
            post.assertOwnedBy(userId)
            postCommandPort.deleteById(postId)
            commentCommandPort.deleteByPostId(postId)
        }
}
