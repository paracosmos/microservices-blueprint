package com.matoo.user.adapter.out.persistence.user

import com.matoo.user.adapter.out.persistence.provider.ProviderEntity
import com.matoo.user.domain.model.SupportedLocale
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
import org.hibernate.annotations.DynamicUpdate
import org.hibernate.annotations.SQLRestriction
import java.time.Instant

// Updates only the columns a save changed, so a stale save cannot undo an email verified meanwhile.
@DynamicUpdate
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
    // Read only here: written by AdminMemberPersistenceAdapter. Read it before saving, like the role.
    @Column(name = "suspended_at", insertable = false, updatable = false)
    val suspendedAt: Instant? = null,
    @Column(name = "email_verified_at")
    var emailVerifiedAt: Instant? = null,
    // Written on insert only; later changes go through UserJpaRepository.updateProfile.
    @ColumnDefault("'ko'")
    @Column(name = "locale", length = 10, nullable = false, updatable = false)
    val locale: String = SupportedLocale.DEFAULT.tag,
    // The second factor is read only here: written by UserTotpJpaRepository; the auth module seals the secret.
    @Column(name = "totp_secret_enc", length = 128, insertable = false, updatable = false)
    val totpSecretEnc: String? = null,
    // Version of the key that sealed totp_secret_enc.
    @Column(name = "totp_key_version", insertable = false, updatable = false)
    val totpKeyVersion: Short? = null,
    // When TOTP was turned on; null means off.
    @Column(name = "totp_enabled_at", insertable = false, updatable = false)
    val totpEnabledAt: Instant? = null,
    // The last accepted TOTP step; that step and earlier ones are refused.
    @Column(name = "totp_last_used_step", insertable = false, updatable = false)
    val totpLastUsedStep: Long? = null,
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
