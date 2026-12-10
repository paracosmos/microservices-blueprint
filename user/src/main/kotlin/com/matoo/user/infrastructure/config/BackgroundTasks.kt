package com.matoo.user.infrastructure.config

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.springframework.boot.web.server.context.WebServerApplicationContext
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import java.time.Duration
import kotlin.coroutines.CoroutineContext

/** Scope for work that outlives a request; shutdown lets running tasks finish briefly, then cancels them. */
@Component
class BackgroundTasks :
    CoroutineScope,
    SmartLifecycle {
    companion object {
        private val DRAIN: Duration = Duration.ofSeconds(10)
    }

    private val job = SupervisorJob()
    override val coroutineContext: CoroutineContext = job + Dispatchers.IO

    @Volatile
    private var running = false

    override fun start() {
        running = true
    }

    // Drains after the web server stops taking requests and while Redis (phase 0) is still up.
    override fun stop() {
        runBlocking {
            withTimeoutOrNull(DRAIN.toMillis()) { job.children.toList().joinAll() }
            job.cancelAndJoin()
        }
        running = false
    }

    override fun isRunning(): Boolean = running

    override fun getPhase(): Int = WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE - 1
}
