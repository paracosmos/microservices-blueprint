package com.matoo.board.adapter.`in`.scheduler

import com.matoo.board.application.port.`in`.FileUseCase
import com.matoo.board.infrastructure.storage.StorageProperties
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
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

/** While file storage is on, removes pending uploads that were never confirmed, every [EVERY]. */
@Component
class PendingFileSweepRunner(
    private val files: FileUseCase,
    private val properties: StorageProperties,
) : SmartLifecycle {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null

    override fun start() {
        if (!properties.enabled) return
        loop =
            scope.launch {
                while (isActive) {
                    // Anything removed may mean a backlog: go again at once.
                    if (sweep() == 0) delay(EVERY.toMillis())
                }
            }
    }

    override fun stop() {
        runBlocking { loop?.cancelAndJoin() }
        loop = null
    }

    override fun isRunning(): Boolean = loop?.isActive == true

    @Suppress("TooGenericExceptionCaught")
    private suspend fun sweep(): Int =
        try {
            files.sweepStalePending(Instant.now()).also { if (it > 0) logger.info("removed {} unconfirmed uploads", it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Pending file sweep failed, will retry", e)
            0
        }

    private companion object {
        val logger = LoggerFactory.getLogger(PendingFileSweepRunner::class.java)!!
        val EVERY: Duration = Duration.ofMinutes(30)
    }
}
