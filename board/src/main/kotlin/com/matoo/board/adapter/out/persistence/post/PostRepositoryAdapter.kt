package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.domain.model.Post
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostQueryPort
import com.matoo.core.constant.IdType
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

@Component("postRepositoryAdapter")
class PostRepositoryAdapter(
    private val postJpaRepository: PostJpaRepository,
    private val postMapper: PostMapper,
) : PostCommandPort, PostQueryPort {

    override fun save(
        data: Post
    ): Post {
        val entity = postMapper.toEntity(data)
        val saved = postJpaRepository.save(entity)
        return postMapper.toDomain(saved)
    }

    override fun findById(id: IdType): Post? {
        return postJpaRepository.findByIdOrNull(id)?.let { postMapper.toDomain(it) }
    }

    override fun deleteById(id: IdType) {
        // post 만 soft-delete 한다. 동일 postId 댓글의 cascade 정리는 PostService.delete 의
        // 단일 트랜잭션 블록(CommentCommandPort.deleteByPostId)에서 함께 원자화된다.
        postJpaRepository.softDeleteById(id)
    }
}
