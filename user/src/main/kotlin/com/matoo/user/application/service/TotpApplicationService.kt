package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.SealedTotp
import com.matoo.user.application.model.TotpRecord
import com.matoo.user.application.model.TotpSecret
import com.matoo.user.application.port.`in`.TotpUseCase
import com.matoo.user.application.port.out.UserTotpPort
import org.springframework.stereotype.Service

@Service
class TotpApplicationService(
    private val totpPort: UserTotpPort,
    private val txExecutor: TxExecutor,
) : TotpUseCase {
    override suspend fun find(userId: IdType): TotpRecord? = txExecutor.readTx { totpPort.find(userId) }

    override suspend fun enable(
        userId: IdType,
        secret: TotpSecret,
        step: Long,
        recoveryHashes: List<String>,
    ): Boolean =
        txExecutor.tx {
            totpPort.enable(userId, secret, step).also { if (it) totpPort.replaceRecoveryCodes(userId, recoveryHashes) }
        }

    override suspend fun disable(userId: IdType): Boolean =
        txExecutor.tx {
            totpPort.disable(userId).also { if (it) totpPort.replaceRecoveryCodes(userId, emptyList()) }
        }

    override suspend fun spendStep(
        userId: IdType,
        step: Long,
    ): Boolean = txExecutor.tx { totpPort.spendStep(userId, step) }

    override suspend fun spendRecoveryCode(
        userId: IdType,
        hash: String,
    ): Boolean = txExecutor.tx { totpPort.spendRecoveryCode(userId, hash) }

    override suspend fun replaceRecoveryCodes(
        userId: IdType,
        hashes: List<String>,
    ): Boolean =
        txExecutor.tx {
            totpPort.lockEnabled(userId).also { if (it) totpPort.replaceRecoveryCodes(userId, hashes) }
        }

    override suspend fun sealedWithOtherKeys(
        keyVersion: Short,
        after: String,
        limit: Int,
    ): List<SealedTotp> = txExecutor.readTx { totpPort.sealedWithOtherKeys(keyVersion, after, limit) }

    override suspend fun reseal(
        userId: IdType,
        old: TotpSecret,
        new: TotpSecret,
    ): Boolean = txExecutor.tx { totpPort.reseal(userId, old, new) }
}
