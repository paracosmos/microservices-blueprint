package com.matoo.user.application.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/** Sends code mail off the response path, at most [MAX_IN_FLIGHT] at once for account recovery and password reset together. */
@Component
class CodeMailTasks(
    // Application-lifetime scope (BackgroundTasks), so shutdown waits for a send in flight.
    private val scope: CoroutineScope,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val permits = Semaphore(MAX_IN_FLIGHT)

    /** Runs [task] in the background, or drops it when too many are in flight. */
    fun launchOrDrop(
        what: String,
        task: suspend () -> Unit,
    ) {
        if (!permits.tryAcquire()) {
            log.warn("too many code requests in flight; one {} dropped", what)
            return
        }
        scope.launch { logFailure(what, task) }.invokeOnCompletion { permits.release() }
    }

    /** Runs [task] in the background once there is room. */
    fun launchInTurn(
        what: String,
        task: suspend () -> Unit,
    ) {
        scope.launch { permits.withPermit { logFailure(what, task) } }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun logFailure(
        what: String,
        task: suspend () -> Unit,
    ) {
        try {
            task()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.error("{} not sent", what, e)
        }
    }

    companion object {
        const val MAX_IN_FLIGHT = 16
    }
}
