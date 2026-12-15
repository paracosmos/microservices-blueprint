package com.matoo.user.adapter.`in`.auth

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.SealedTotp
import com.matoo.user.application.model.TotpRecord
import com.matoo.user.application.model.TotpSecret
import com.matoo.user.application.port.`in`.TotpUseCase

/** TOTP state in memory: the stored secret of each member, by id. */
class InMemoryTotp : TotpUseCase {
    val secrets = sortedMapOf<String, TotpSecret>()

    override suspend fun find(userId: IdType): TotpRecord? = TotpRecord("$userId@example.com", secrets[userId], 0)

    override suspend fun enable(
        userId: IdType,
        secret: TotpSecret,
        step: Long,
        recoveryHashes: List<String>,
    ): Boolean = secrets.putIfAbsent(userId, secret) == null

    override suspend fun disable(userId: IdType): Boolean = secrets.remove(userId) != null

    override suspend fun spendStep(
        userId: IdType,
        step: Long,
    ): Boolean = false

    override suspend fun spendRecoveryCode(
        userId: IdType,
        hash: String,
    ): Boolean = false

    override suspend fun replaceRecoveryCodes(
        userId: IdType,
        hashes: List<String>,
    ): Boolean = userId in secrets

    override suspend fun sealedWithOtherKeys(
        keyVersion: Short,
        after: String,
        limit: Int,
    ): List<SealedTotp> =
        secrets
            .filter { (id, s) -> s.keyVersion != keyVersion && id > after }
            .map { (id, s) -> SealedTotp(id, s) }
            .take(limit)

    override suspend fun reseal(
        userId: IdType,
        old: TotpSecret,
        new: TotpSecret,
    ): Boolean = secrets.replace(userId, old, new)
}
