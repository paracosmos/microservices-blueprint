package com.matoo.board.application.service.outbox

import com.matoo.board.application.model.OutboxEvent
import com.matoo.board.application.port.out.EventStreamPort
import com.matoo.board.testsupport.FakeOutboxPort
import com.matoo.board.testsupport.NoopTxExecutor
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class OutboxRelayServiceTest {
    private fun event(id: String) = OutboxEvent(id = id, eventType = "board.comment.created", body = """{"eventId":"$id"}""")

    @Test
    fun `publishes pending events once, in order`() =
        runBlocking {
            val outbox = FakeOutboxPort().apply { listOf("e1", "e2").forEach { append(event(it)) } }
            val sent = mutableListOf<String>()
            val relay = OutboxRelayService(outbox, { _, body -> sent.add(body) }, NoopTxExecutor())

            assertEquals(2, relay.relayOnce())
            assertEquals(0, relay.relayOnce())
            assertEquals(listOf("""{"eventId":"e1"}""", """{"eventId":"e2"}"""), sent)
        }

    @Test
    fun `stops at the first broker failure and retries from there`() =
        runBlocking {
            val outbox = FakeOutboxPort().apply { listOf("e1", "e2", "e3").forEach { append(event(it)) } }
            var up = false
            val broker = EventStreamPort { _, body -> up || !body.contains("e2") }
            val relay = OutboxRelayService(outbox, broker, NoopTxExecutor())

            assertEquals(1, relay.relayOnce())
            assertEquals(setOf("e1"), outbox.published.keys)

            up = true
            assertEquals(2, relay.relayOnce())
        }

    @Test
    fun `purges only rows published before the retention`() =
        runBlocking {
            val outbox = FakeOutboxPort().apply { listOf("old", "new").forEach { append(event(it)) } }
            outbox.markPublished(listOf("old"), Instant.now().minus(Duration.ofDays(8)))
            outbox.markPublished(listOf("new"), Instant.now())
            val relay = OutboxRelayService(outbox, { _, _ -> true }, NoopTxExecutor())

            assertEquals(1, relay.purge(Duration.ofDays(7)))
            assertEquals(listOf("new"), outbox.events.map { it.id })
        }
}
