package com.matoo.board.adapter.out.persistence.post

import com.matoo.core.constant.IdType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.PrePersist
import jakarta.persistence.PreUpdate
import jakarta.persistence.Table
import org.hibernate.annotations.ColumnDefault
import org.hibernate.annotations.SQLRestriction
import java.time.Instant

@Entity
@Table(name = "posts")
@SQLRestriction("deleted_at IS NULL")
open class PostEntity(
    @Id
    @Column(name = "id", nullable = false)
    val postId: IdType,
    @Column(name = "author_id", nullable = false)
    var userId: IdType,
    @Column(name = "title", length = 200, nullable = false)
    var title: String,
    // @Lob
    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    var content: String,
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant?,
    @Column(name = "updated_at")
    var updatedAt: Instant? = null,
    @Column(name = "deleted_at")
    var deletedAt: Instant? = null,
    /** Set only by [AdminPostPersistenceAdapter], so saving a stale entity cannot show a hidden post. */
    @Column(name = "hidden_at", insertable = false, updatable = false)
    var hiddenAt: Instant? = null,
    /** Set only by the like statements of PostLikeJpaRepository, so saving a stale entity cannot undo a like. */
    @ColumnDefault("0")
    @Column(name = "like_count", nullable = false, insertable = false, updatable = false)
    val likeCount: Long = 0,
) {
    @PrePersist
    fun onCreate() {
        createdAt = Instant.now()
    }

    @PreUpdate
    fun onUpdate() {
        updatedAt = Instant.now()
    }
}
