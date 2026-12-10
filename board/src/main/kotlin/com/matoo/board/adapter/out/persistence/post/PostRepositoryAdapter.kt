package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostQueryPort
import com.matoo.board.domain.model.Post
import com.matoo.core.constant.IdType
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

@Component("postRepositoryAdapter")
class PostRepositoryAdapter(
    private val postJpaRepository: PostJpaRepository,
    private val postMapper: PostMapper,
) : PostCommandPort,
    PostQueryPort {
    override fun save(data: Post): Post {
        val entity = postMapper.toEntity(data)
        val saved = postJpaRepository.save(entity)
        return postMapper.toDomain(saved)
    }

    override fun findById(id: IdType): Post? = postJpaRepository.findByIdOrNull(id)?.let { postMapper.toDomain(it) }

    override fun deleteById(id: IdType) {
        // Soft-deletes the post only. Cascading cleanup of the same postId's comments happens atomically in
        // PostService.delete's single transaction block (CommentCommandPort.deleteByPostId).
        postJpaRepository.softDeleteById(id)
    }
}
