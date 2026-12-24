package com.matoo.board.adapter.out.persistence.author

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** A row of the author copy (member_profiles); written only through [MemberProfileJpaRepository]'s conditional queries. */
@Entity
@Table(name = "member_profiles")
class MemberProfileEntity(
    @Id
    @Column(name = "user_id", nullable = false, length = 36)
    val userId: String,
    @Column(name = "nickname", length = 50)
    val nickname: String?,
    @Column(name = "avatar_url", length = 2048)
    val avatarUrl: String?,
    @Column(name = "status", nullable = false, length = 20)
    val status: String,
    @Column(name = "version", nullable = false)
    val version: Long,
    @Column(name = "updated_at", nullable = false)
    val updatedAt: Instant,
)
