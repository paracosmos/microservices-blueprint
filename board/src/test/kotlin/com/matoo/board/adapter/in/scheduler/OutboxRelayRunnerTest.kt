package com.matoo.board.adapter.`in`.scheduler

import com.matoo.board.application.model.OutboxEvent
import com.matoo.board.application.port.out.EventStreamPort
import com.matoo.board.application.service.outbox.OutboxRelayService
import com.matoo.board.infrastructure.config.OutboxProperties
import com.matoo.board.testsupport.FakeOutboxPort
import com.matoo.board.testsupport.NoopTxExecutor
import org.springframework.boot.web.server.context.WebServerApplicationContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OutboxRelayRunnerTest {
    private fun event(id: String) = OutboxEvent(id = id, eventType = "board.comment.created", body = id)

    @Test
    fun `relays while running and makes a last pass on stop`() {
        val outbox = FakeOutboxPort().apply { append(event("e1")) }
        val sent = mutableListOf<String>()
        val relay = OutboxRelayService(outbox, { _, body -> synchronized(sent) { sent.add(body) } }, NoopTxExecutor())
        val runner = OutboxRelayRunner(relay, OutboxProperties(relayIntervalMs = 60_000))

        runner.start()
        assertTrue(runner.isRunning)
        outbox.append(event("e2"))
        runner.stop()

        assertFalse(runner.isRunning)
        assertEquals(listOf("e1", "e2"), sent)
    }

    @Test
    fun `a failing broker does not stop the runner`() {
        val outbox = FakeOutboxPort().apply { append(event("e1")) }
        val relay = OutboxRelayService(outbox, EventStreamPort { _, _ -> error("broker down") }, NoopTxExecutor())
        val runner = OutboxRelayRunner(relay, OutboxProperties(relayIntervalMs = 10))

        runner.start()
        Thread.sleep(50)
        assertTrue(runner.isRunning)
        runner.stop()

        assertTrue(outbox.published.isEmpty())
    }

    @Test
    fun `stops after the web server and before Redis`() {
        val runner = OutboxRelayRunner(OutboxRelayService(FakeOutboxPort(), { _, _ -> true }, NoopTxExecutor()), OutboxProperties())

        assertTrue(runner.phase in 1 until WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE)
    }
}
