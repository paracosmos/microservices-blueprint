package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.infrastructure.config.withdrawal.WithdrawalProperties
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

@Service
class WithdrawalApplicationService(
    private val userCommandPort: UserCommandPort,
    private val userQueryPort: UserQueryPort,
    private val sessionPort: SessionPort,
    private val changes: MemberChangeLock,
    private val txExecutor: TxExecutor,
    private val properties: WithdrawalProperties,
    private val clock: Clock = Clock.systemUTC(),
) : WithdrawalUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    override suspend fun withdraw(userId: IdType) = changes.oneChangeAtATime(userId) { withdrawLocked(userId) }

    override suspend fun restore(userId: IdType): Boolean = changes.oneChangeAtATime(userId) { restoreLocked(userId) }

    private suspend fun withdrawLocked(userId: IdType) {
        // Revoked first: if the store cannot answer nothing changes and the client retries.
        changes.orUnavailable("access could not be revoked") { sessionPort.revokeAccess(userId) }
        // A member already withdrawn (a token from before the withdrawal) stays revoked.
        if (!deleteOrReinstate(userId)) throw DomainException(ErrorCode.NOT_FOUND)
        // Refresh already refuses a withdrawn member; restore ends the sessions again.
        try {
            sessionPort.endAll(userId)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            log.warn("member withdrew; sessions not ended", e)
        }
    }

    /** Withdraws in the database; an infrastructure failure takes the member off the revocation list again. */
    private suspend fun deleteOrReinstate(userId: IdType): Boolean {
        val result = runCatching { txExecutor.tx { userCommandPort.deleteById(userId) } }
        val failure = result.exceptionOrNull()
        // Only an infrastructure failure undoes the revocation: after a cancellation the commit may have
        // gone through, and a domain refusal keeps the member revoked.
        if (failure is RuntimeException && failure !is CancellationException && failure !is DomainException) {
            reinstateQuietly(userId, "withdrawal failed")
        }
        return result.getOrThrow()
    }

    private suspend fun restoreLocked(userId: IdType): Boolean {
        // Sessions from before the withdrawal must not come back with the account.
        changes.orUnavailable("sessions could not be ended") { sessionPort.endAll(userId) }
        if (!txExecutor.tx { userCommandPort.restoreWithdrawn(userId, cutoff()) }) return false
        // Only after the restore: a failed one must leave the member revoked.
        reinstateQuietly(userId, "account restored")
        return true
    }

    /** Takes [userId] off the revocation list; a failure only delays the member's writes until the entry expires. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun reinstateQuietly(
        userId: IdType,
        what: String,
    ) {
        try {
            sessionPort.reinstateAccess(userId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.warn("{}; writes refused until the revocation expires", what, e)
        }
    }

    override suspend fun findRestorable(email: String): IdType? =
        txExecutor.readTx { userQueryPort.findDeletedUserIdByEmail(email, cutoff()) }

    override suspend fun purgeWithdrawn(): Int {
        val cutoff = cutoff()
        var total = 0
        do {
            val purged = txExecutor.tx { userCommandPort.purgeWithdrawnBefore(cutoff, PURGE_BATCH) }
            total += purged
        } while (purged == PURGE_BATCH)
        return total
    }

    private fun cutoff(): Instant = clock.instant().minus(Duration.ofDays(properties.withdrawnMemberDays)).truncatedTo(ChronoUnit.SECONDS)

    companion object {
        const val PURGE_BATCH = 500
    }
}
