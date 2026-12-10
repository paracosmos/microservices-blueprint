package com.matoo.user.infrastructure.config

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.springframework.beans.factory.DisposableBean
import org.springframework.stereotype.Component
import java.time.Duration
import kotlin.coroutines.CoroutineContext

/** Scope for work that outlives a request; shutdown lets running tasks finish briefly, then cancels them. */
@Component
class BackgroundTasks :
    CoroutineScope,
    DisposableBean {
    companion object {
        private val DRAIN: Duration = Duration.ofSeconds(10)
    }

    private val job = SupervisorJob()
    override val coroutineContext: CoroutineContext = job + Dispatchers.IO

    override fun destroy() =
        runBlocking {
            withTimeoutOrNull(DRAIN.toMillis()) { job.children.toList().joinAll() }
            job.cancelAndJoin()
        }
}
