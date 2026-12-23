package com.matoo.user.application.service

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.port.`in`.AccountRecoveryUseCase
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.domain.model.recovery.RecoveryCode
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service

/**
 * Anonymous withdrawn-account recovery orchestration.
 *
 * Database work goes through the withdrawal use case; Redis (code storage) and email stay outside its transactions.
 * Enumeration prevention: a request always completes normally (the controller returns a uniform 202), and every submit
 * failure throws the same DomainException (BAD_REQUEST). The lookup, issuing and sending all run in a fire-and-forget
 * coroutine off the response path, so response latency does not reveal whether the account exists.
 */
@Service
class AccountRecoveryApplicationService(
    @Qualifier("recoveryCodeStore")
    private val recoveryCodeStorePort: RecoveryCodeStorePort,
    private val emailUseCase: EmailUseCase,
    private val withdrawalUseCase: WithdrawalUseCase,
    private val recoveryProperties: RecoveryProperties,
    private val codeMailTasks: CodeMailTasks,
) : AccountRecoveryUseCase {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun requestRecovery(email: String) {
        val address = normalize(email)
        // Everything runs off the response path (fire-and-forget), so response time is the same whether or not the account exists.
        codeMailTasks.launchOrDrop("account recovery code") {
            // Not withdrawn within the retention (missing, active or expired): do nothing.
            val member = withdrawalUseCase.findRestorable(address) ?: return@launchOrDrop
            val rawCode = RecoveryCode.generate(recoveryProperties.codeLength)
            // Redis storage and email sending are outside the tx. No mail within the cooldown or past the attempt limit.
            if (recoveryCodeStorePort.issue(address, RecoveryCode.hash(rawCode))) {
                emailUseCase.sendAccountRecoveryMail(to = address, locale = member.locale, code = rawCode)
            }
        }
    }

    override suspend fun confirmRecovery(
        email: String,
        code: String,
    ) {
        val address = normalize(email)
        val storedHash = recoveryCodeStorePort.find(address) ?: fail()

        val attempts = recoveryCodeStorePort.incrementAttempts(address)
        if (attempts > recoveryProperties.maxAttempts) {
            // The counter stays for its window, so asking for a new code does not grant new attempts.
            recoveryCodeStorePort.invalidate(address)
            fail()
        }

        val normalized = code.trim().uppercase()
        if (!RecoveryCode.matches(normalized, storedHash)) {
            fail()
        }

        val userId = withdrawalUseCase.findRestorable(address)?.userId ?: fail()

        // Only within the retention; old sessions end with it. The code is single use.
        if (!withdrawalUseCase.restore(userId)) fail()
        // A code left behind is harmless (it only checks against withdrawn members), so a failure here keeps the 204.
        try {
            recoveryCodeStorePort.clear(address)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            logger.warn("Account recovered; recovery code not cleared", e)
        }
    }

    // Sign-up stores emails trimmed and lower-cased; look them up the same way.
    private fun normalize(email: String): String = email.trim().lowercase()

    // Collapse every failure into the same exception so active, withdrawn and missing cannot be told apart.
    private fun fail(): Nothing = throw DomainException(ErrorCode.BAD_REQUEST, "INVALID_RECOVERY_REQUEST")
}
