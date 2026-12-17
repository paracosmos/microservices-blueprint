package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.port.out.SessionPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/** Orders the account changes of one member that also touch the session store. */
@Component
class MemberChangeLock(
    private val sessionPort: SessionPort,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Runs [change] while no other locked change of [userId] runs: CONFLICT while another
     * request holds the lock, SERVICE_UNAVAILABLE when it cannot be taken.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun <T> oneChangeAtATime(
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
     * Runs a store [call]; SERVICE_UNAVAILABLE ("[what], try again") when it fails.
     * The port does not name its store's exceptions, so any runtime failure counts.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun <T> orUnavailable(
        what: String,
        call: suspend () -> T,
    ): T =
        try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.error("store call failed: {}", what, e)
            throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "$what, try again", e)
        }

    /** Takes [userId] off the revocation list; a failure only delays the member's writes until the entry expires. */
    suspend fun reinstateQuietly(
        userId: IdType,
        what: String,
    ) = quietly("$what; writes refused until the revocation expires") { sessionPort.reinstateAccess(userId) }

    /**
     * After a change that failed: reinstates [userId] only while [isActive]. Read again, because a commit can
     * succeed and only its reply be lost, or the member was shut out before this change.
     */
    suspend fun reinstateIfActive(
        userId: IdType,
        what: String,
        isActive: suspend () -> Boolean,
    ) = quietly("$what; its state could not be read") { if (isActive()) reinstateQuietly(userId, what) }

    /** Runs a [call] that must not fail the change already made; a failure is logged as [warning]. */
    @Suppress("TooGenericExceptionCaught")
    suspend fun quietly(
        warning: String,
        call: suspend () -> Unit,
    ) {
        try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.warn(warning, e)
        }
    }
}
