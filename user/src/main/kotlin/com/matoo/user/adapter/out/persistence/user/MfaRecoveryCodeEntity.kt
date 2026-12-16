package com.matoo.user.adapter.out.persistence.user

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table
import java.io.Serializable
import java.time.Instant

/** One single-use recovery code of a member; only its SHA-256 is stored (V15). */
@Entity
@Table(name = "mfa_recovery_codes")
@IdClass(MfaRecoveryCodeEntity.Key::class)
class MfaRecoveryCodeEntity(
    @Id
    @Column(name = "user_id", nullable = false, length = 36)
    var userId: String,
    @Id
    @Column(name = "code_hash", nullable = false, length = 64)
    var codeHash: String,
    @Column(name = "used_at")
    var usedAt: Instant? = null,
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant,
) {
    /** The composite primary key (user_id, code_hash). */
    data class Key(
        val userId: String = "",
        val codeHash: String = "",
    ) : Serializable {
        private companion object {
            private const val serialVersionUID = 1L
        }
    }
}
