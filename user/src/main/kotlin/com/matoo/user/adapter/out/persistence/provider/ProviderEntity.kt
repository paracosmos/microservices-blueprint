package com.matoo.user.adapter.out.persistence.provider

import com.matoo.user.adapter.out.persistence.user.UserEntity
import com.matoo.user.domain.model.provider.ProviderKey
import jakarta.persistence.Column
import jakarta.persistence.Convert
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.PrePersist
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant

@Entity
@Table(
    name = "user_identities",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["user_id", "provider"]),
        UniqueConstraint(columnNames = ["provider", "provider_uid"]),
    ],
)
open class ProviderEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    var providerId: String,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    var user: UserEntity,
    @Convert(converter = ProviderKeyConverter::class)
    @Column(name = "provider", nullable = false, length = 20)
    var providerKey: ProviderKey,
    @Column(name = "provider_uid", nullable = false, length = 200)
    var providerUid: String,
    @Column(name = "provider_name", length = 512)
    var providerName: String? = null,
    @Column(name = "provider_picture", columnDefinition = "TEXT")
    var providerPicture: String? = null,
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant? = null,
) {
    @PrePersist
    fun onCreate() {
        createdAt = Instant.now()
    }
}
