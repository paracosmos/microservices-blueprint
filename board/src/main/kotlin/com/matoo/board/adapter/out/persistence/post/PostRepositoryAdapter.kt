package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.application.port.out.PostCommandPort
import com.matoo.board.application.port.out.PostLoadPort
import com.matoo.board.domain.model.Post
import com.matoo.core.constant.IdType
import org.springframework.stereotype.Component

@Component("postRepositoryAdapter")
class PostRepositoryAdapter(
    private val postJpaRepository: PostJpaRepository,
    private val postMapper: PostMapper,
) : PostCommandPort,
    PostLoadPort {
    override fun save(data: Post): Post {
        val entity = postMapper.toEntity(data)
        val saved = postJpaRepository.save(entity)
        return postMapper.toDomain(saved)
    }

    override fun findById(id: IdType): Post? = postJpaRepository.findByPostIdAndHiddenAtIsNull(id)?.let { postMapper.toDomain(it) }

    override fun lock(id: IdType): Post? = postJpaRepository.lockVisible(id)?.let { postMapper.toDomain(it) }

    override fun lockShared(id: IdType): Post? = postJpaRepository.shareVisible(id)?.let { postMapper.toDomain(it) }

    // Soft-deletes the post only; the services remove its comments in the same transaction.
    override fun deleteById(id: IdType): Boolean = postJpaRepository.softDeleteById(id) > 0
}
