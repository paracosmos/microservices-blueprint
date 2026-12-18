package com.matoo.board.adapter.out.persistence.like

import com.matoo.core.constant.IdType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table
import java.io.Serializable
import java.time.Instant

/** A member's like of a post; written only through [PostLikeJpaRepository]'s statements and deleted when taken back. */
@Entity
@Table(name = "post_likes")
@IdClass(PostLikeId::class)
class PostLikeEntity(
    @Id
    @Column(name = "post_id", nullable = false, length = 36)
    val postId: IdType,
    @Id
    @Column(name = "user_id", nullable = false, length = 36)
    val userId: IdType,
    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,
)

data class PostLikeId(
    val postId: IdType = "",
    val userId: IdType = "",
) : Serializable {
    companion object {
        private const val serialVersionUID = 1L
    }
}
