package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.adapter.out.persistence.comment.CommentJpaRepository
import com.matoo.board.domain.model.Post
import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostQueryPort
import com.matoo.core.constant.IdType
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

@Component("postRepositoryAdapter")
class PostRepositoryAdapter(
    private val postJpaRepository: PostJpaRepository,
    private val postMapper: PostMapper,
    private val commentJpaRepository: CommentJpaRepository,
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

    @Transactional
    override fun deleteById(id: IdType) {
        // post 와 그에 속한 comment 를 단일 트랜잭션에서 함께 soft-delete 하여 고아 댓글을 방지한다.
        // Comment 는 board 와 동일 서비스·동일 DB 의 다른 어그리거트이므로 강한 일관성(단일 tx)이 적절하다.
        postJpaRepository.softDeleteById(id)
        commentJpaRepository.softDeleteByPostId(id)
    }
}
