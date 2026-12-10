package com.matoo.user.application.service

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.port.`in`.AccountRecoveryUseCase
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.recovery.RecoveryCode
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * Anonymous withdrawn-account recovery orchestration.
 *
 * Transaction rules: database work inside tx/readTx blocks, Redis (code storage) and email outside.
 * Enumeration prevention: a request always completes normally whether or not it is a no-op (the controller returns a uniform 202), and
 * every submit failure throws the same DomainException (BAD_REQUEST). In the withdrawn-account branch, code issuing and sending
 * run in a fire-and-forget coroutine off the response path, which also closes the timing side channel
 * where response latency would reveal that the account exists.
 */
@Service
class AccountRecoveryApplicationService(
    private val userQueryPort: UserQueryPort,
    private val recoveryCodeStorePort: RecoveryCodeStorePort,
    private val emailUseCase: EmailUseCase,
    private val withdrawalUseCase: WithdrawalUseCase,
    private val txExecutor: TxExecutor,
    private val recoveryProperties: RecoveryProperties,
    // Application-lifetime scope (BackgroundTasks), so shutdown waits for a send in flight.
    private val recoveryScope: CoroutineScope,
) : AccountRecoveryUseCase {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun requestRecovery(email: String) {
        // If it is not a withdrawn account (missing or active), do nothing, so sending does not reveal the account.
        val userId = txExecutor.readTx { userQueryPort.findDeletedUserIdByEmail(email) }
        if (userId == null) {
            return
        }

        // Issue and send off the response path (fire-and-forget): response time is the same whether or not the account exists.
        recoveryScope.launch {
            runCatching {
                val rawCode = RecoveryCode.generate(recoveryProperties.codeLength)
                val codeHash = RecoveryCode.hash(rawCode)
                // Redis storage and email sending are outside the tx.
                recoveryCodeStorePort.issue(email, codeHash)
                emailUseCase.sendAccountRecoveryMail(to = email, code = rawCode)
            }.onFailure {
                // Even if issuing or sending fails, the uniform response has already returned. The code expires with its TTL.
                logger.error("Failed to issue/send account recovery code", it)
            }
        }
    }

    override suspend fun confirmRecovery(
        email: String,
        code: String,
    ) {
        val storedHash = recoveryCodeStorePort.find(email) ?: fail()

        val attempts = recoveryCodeStorePort.incrementAttempts(email)
        if (attempts > recoveryProperties.maxAttempts) {
            // The counter stays for its window, so asking for a new code does not grant new attempts.
            recoveryCodeStorePort.invalidate(email)
            fail()
        }

        val normalized = code.trim().uppercase()
        if (!RecoveryCode.matches(normalized, storedHash)) {
            fail()
        }

        val userId = txExecutor.readTx { userQueryPort.findDeletedUserIdByEmail(email) } ?: fail()

        // Only within the retention; old sessions end with it. The code is single use.
        if (!withdrawalUseCase.restore(userId)) fail()
        recoveryCodeStorePort.clear(email)
    }

    // Collapse every failure into the same exception so active, withdrawn and missing cannot be told apart.
    private fun fail(): Nothing = throw DomainException(ErrorCode.BAD_REQUEST, "INVALID_RECOVERY_REQUEST")
}
