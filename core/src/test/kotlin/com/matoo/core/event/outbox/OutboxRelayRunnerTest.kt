package com.matoo.core.event.outbox

import com.matoo.core.event.outbox.EventStreamPort
import com.matoo.core.event.outbox.OutboxEvent
import com.matoo.core.event.outbox.OutboxRelayService
import com.matoo.core.testsupport.FakeOutboxPort
import com.matoo.core.testsupport.NoopTxExecutor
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
        val relay = OutboxRelayService(outbox, { _, body -> synchronized(sent) { sent.add(body) } }, NoopTxExecutor(), STREAM)
        val runner = OutboxRelayRunner(relay, 60_000, 7)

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
        val relay = OutboxRelayService(outbox, EventStreamPort { _, _ -> error("broker down") }, NoopTxExecutor(), STREAM)
        val runner = OutboxRelayRunner(relay, 10, 7)

        runner.start()
        Thread.sleep(50)
        assertTrue(runner.isRunning)
        runner.stop()

        assertTrue(outbox.published.isEmpty())
    }

    @Test
    fun `stops after the web server and before Redis`() {
        val runner = OutboxRelayRunner(OutboxRelayService(FakeOutboxPort(), { _, _ -> true }, NoopTxExecutor(), STREAM), 1000, 7)

        assertTrue(runner.phase in 1 until WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE)
    }
}
