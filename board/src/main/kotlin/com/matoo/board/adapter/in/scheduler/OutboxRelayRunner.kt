package com.matoo.board.adapter.`in`.scheduler

import com.matoo.board.application.service.outbox.OutboxRelayService
import com.matoo.board.infrastructure.config.OutboxProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.boot.web.server.context.WebServerApplicationContext
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

/** Runs the outbox relay for the life of the application; stopping makes one last pass. */
@Component
class OutboxRelayRunner(
    private val relay: OutboxRelayService,
    private val properties: OutboxProperties,
) : SmartLifecycle {
    companion object {
        private val logger = LoggerFactory.getLogger(OutboxRelayRunner::class.java)
        private val PURGE_EVERY: Duration = Duration.ofHours(1)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null

    override fun start() {
        loop =
            scope.launch {
                var nextPurge = Instant.now()
                while (isActive) {
                    val sent = pass()
                    if (!Instant.now().isBefore(nextPurge)) {
                        purge()
                        nextPurge = Instant.now().plus(PURGE_EVERY)
                    }
                    // A full batch means a backlog: go again at once.
                    if (sent < OutboxRelayService.BATCH_SIZE) delay(properties.relayIntervalMs)
                }
            }
    }

    override fun stop() {
        runBlocking {
            loop?.cancelAndJoin()
            // Events written just before shutdown are not left for the next start.
            pass()
        }
        loop = null
    }

    override fun isRunning(): Boolean = loop?.isActive == true

    // Stops after the web server has drained requests and before the Redis connection factory (phase 0).
    override fun getPhase(): Int = WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE - 1

    @Suppress("TooGenericExceptionCaught")
    private suspend fun pass(): Int =
        try {
            relay.relayOnce()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Outbox relay failed, will retry", e)
            0
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun purge() {
        try {
            val purged = relay.purge(Duration.ofDays(properties.outboxRetentionDays))
            if (purged > 0) logger.info("Purged {} published outbox rows", purged)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Purging the outbox failed", e)
        }
    }
}
