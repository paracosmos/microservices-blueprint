package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.infrastructure.config.withdrawal.WithdrawalProperties
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

@Service
class WithdrawalApplicationService(
    private val userCommandPort: UserCommandPort,
    private val sessionPort: SessionPort,
    private val txExecutor: TxExecutor,
    private val properties: WithdrawalProperties,
    private val clock: Clock = Clock.systemUTC(),
) : WithdrawalUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    @Suppress("TooGenericExceptionCaught")
    override suspend fun withdraw(userId: IdType) {
        txExecutor.tx { userCommandPort.deleteById(userId) }
        // Refresh already refuses a withdrawn member; restore ends the sessions again.
        try {
            sessionPort.endAll(userId)
        } catch (e: Exception) {
            log.warn("member withdrew; sessions not ended", e)
        }
    }

    override suspend fun restore(userId: IdType): Boolean {
        // Sessions from before the withdrawal must not come back with the account.
        sessionPort.endAll(userId)
        return txExecutor.tx { userCommandPort.restoreWithdrawn(userId, cutoff()) }
    }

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
