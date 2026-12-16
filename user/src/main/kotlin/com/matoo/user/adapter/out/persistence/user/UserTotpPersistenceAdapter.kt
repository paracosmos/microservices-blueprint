package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.SealedTotp
import com.matoo.user.application.model.TotpRecord
import com.matoo.user.application.model.TotpSecret
import com.matoo.user.application.port.out.UserTotpPort
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class UserTotpPersistenceAdapter(
    private val users: UserJpaRepository,
    private val totp: UserTotpJpaRepository,
    private val recoveryCodes: MfaRecoveryCodeJpaRepository,
) : UserTotpPort {
    override fun find(userId: IdType): TotpRecord? {
        val user = users.findByUserId(userId) ?: return null
        val sealed = user.totpSecretEnc
        val version = user.totpKeyVersion
        val secret = if (user.totpEnabledAt != null && sealed != null && version != null) TotpSecret(sealed, version) else null
        val left = if (secret == null) 0 else recoveryCodes.countUnused(userId).toInt()
        return TotpRecord(user.email, secret, left)
    }

    override fun enable(
        userId: IdType,
        secret: TotpSecret,
        step: Long,
    ): Boolean = totp.enable(userId, secret.sealed, secret.keyVersion, step, Instant.now()) == 1

    override fun disable(userId: IdType): Boolean = totp.disable(userId, Instant.now()) == 1

    override fun spendStep(
        userId: IdType,
        step: Long,
    ): Boolean = totp.spendStep(userId, step) == 1

    override fun lockEnabled(userId: IdType): Boolean = totp.lockEnabled(userId) != null

    override fun replaceRecoveryCodes(
        userId: IdType,
        hashes: List<String>,
    ) {
        recoveryCodes.deleteByUser(userId)
        val now = Instant.now()
        recoveryCodes.saveAll(hashes.map { MfaRecoveryCodeEntity(userId = userId, codeHash = it, createdAt = now) })
        recoveryCodes.flush()
    }

    override fun spendRecoveryCode(
        userId: IdType,
        hash: String,
    ): Boolean = recoveryCodes.spend(userId, hash, Instant.now()) == 1

    override fun sealedWithOtherKeys(
        keyVersion: Short,
        after: String,
        limit: Int,
    ): List<SealedTotp> =
        totp.sealedWithOtherKeys(keyVersion, after, limit).map {
            SealedTotp(it.getId(), TotpSecret(it.getSealed(), it.getKeyVersion()))
        }

    override fun reseal(
        userId: IdType,
        old: TotpSecret,
        new: TotpSecret,
    ): Boolean = totp.reseal(userId, old.sealed, old.keyVersion, new.sealed, new.keyVersion, Instant.now()) == 1
}
