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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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
    private val txExecutor: TxExecutor,
    private val properties: WithdrawalProperties,
    private val clock: Clock = Clock.systemUTC(),
) : WithdrawalUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    override suspend fun withdraw(userId: IdType) = oneChangeAtATime(userId) { withdrawLocked(userId) }

    override suspend fun restore(userId: IdType): Boolean = oneChangeAtATime(userId) { restoreLocked(userId) }

    private suspend fun withdrawLocked(userId: IdType) {
        // Revoked first: if the store cannot answer nothing changes and the client retries.
        orUnavailable("access could not be revoked") { sessionPort.revokeAccess(userId) }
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
    @Suppress("TooGenericExceptionCaught")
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
        orUnavailable("sessions could not be ended") { sessionPort.endAll(userId) }
        if (!txExecutor.tx { userCommandPort.restoreWithdrawn(userId, cutoff()) }) return false
        // Only after the restore: a failed one must leave the member revoked.
        reinstateQuietly(userId, "account restored")
        return true
    }

    /**
     * Runs [change] while no other withdrawal, restore or recovery of [userId] runs: CONFLICT while another
     * request holds the lock, SERVICE_UNAVAILABLE when it cannot be taken.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> oneChangeAtATime(
        userId: IdType,
        change: suspend () -> T,
    ): T {
        val token =
            orUnavailable("the account could not be locked") { sessionPort.lock(userId) }
                ?: throw DomainException(ErrorCode.CONFLICT, "another change to this account is in progress, try again")
        try {
            return change()
        } finally {
            // Released even when the request was cancelled, so the next one need not wait for expiry.
            try {
                withContext(NonCancellable) { sessionPort.unlock(userId, token) }
            } catch (e: RuntimeException) {
                log.warn("account lock not released; it expires on its own", e)
            }
        }
    }

    /**
     * Runs a session store [call]; SERVICE_UNAVAILABLE ("[what], try again") when it fails.
     * The port does not name its store's exceptions, so any runtime failure counts.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> orUnavailable(
        what: String,
        call: suspend () -> T,
    ): T =
        try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.error("account change refused: {}", what, e)
            throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "$what, try again", e)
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
