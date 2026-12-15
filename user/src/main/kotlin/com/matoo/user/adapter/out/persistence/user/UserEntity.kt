package com.matoo.user.adapter.out.persistence.user

import com.matoo.user.adapter.out.persistence.provider.ProviderEntity
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.OneToMany
import jakarta.persistence.PrePersist
import jakarta.persistence.PreUpdate
import jakarta.persistence.Table
import org.hibernate.annotations.ColumnDefault
import org.hibernate.annotations.SQLRestriction
import java.time.Instant

@Entity
@Table(name = "users")
@SQLRestriction("deleted_at IS NULL")
open class UserEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    var userId: String,
    @Column(name = "email", nullable = false, length = 512)
    var email: String,
    @Column(name = "nickname", length = 50, nullable = false)
    var name: String? = null,
    // Written on insert only; later changes go through UserJpaRepository.updatePassword, so a stale save cannot undo one.
    @Column(name = "password_hash", length = 512, updatable = false)
    var password: String? = null,
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant,
    @Column(name = "updated_at")
    var updatedAt: Instant? = null,
    @Column(name = "deleted_at")
    var deletedAt: Instant? = null,
    // Read only here: written by UserJpaRepository.grantAdmin and operator SQL. The entity
    // returned by save() does not carry it, so read the role before saving.
    @Column(name = "role", length = 20, insertable = false, updatable = false)
    val role: String? = null,
    // Read only here: written by UserJpaRepository.updatePassword.
    @Column(name = "password_changed_at", insertable = false, updatable = false)
    val passwordChangedAt: Instant? = null,
    @Column(name = "email_verified_at")
    var emailVerifiedAt: Instant? = null,
    // Read only here: written by UserTotpJpaRepository.updateTotpSecret; sealed by the auth module.
    @Column(name = "totp_secret_enc", length = 128, insertable = false, updatable = false)
    val totpSecretEnc: String? = null,
    // Read only here: raised by UserJpaRepository.bumpProfileVersion with every recorded member event.
    @ColumnDefault("0")
    @Column(name = "profile_version", nullable = false, insertable = false, updatable = false)
    val profileVersion: Long = 0,
    @OneToMany(
        mappedBy = "user",
        cascade = [CascadeType.ALL],
        fetch = FetchType.LAZY,
    )
    var providers: MutableList<ProviderEntity> = mutableListOf(),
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
