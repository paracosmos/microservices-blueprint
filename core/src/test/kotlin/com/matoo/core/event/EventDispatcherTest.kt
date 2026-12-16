package com.matoo.core.event

import com.matoo.core.event.dto.EventDto
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

data class ThingChangedEvent(
    val thingId: String,
) : EventDto

class EventDispatcherTest {
    private val received = mutableListOf<ThingChangedEvent>()
    private val dispatcher =
        EventDispatcher(
            listOf(
                object : AbstractTopicHandler<ThingChangedEvent>(
                    "sample.thing.changed",
                    ThingChangedEvent::class.java,
                    EventHandler { received.add(it) },
                ) {},
            ),
        )

    private fun entry(json: String) = mapOf("event" to json)

    @Test
    fun `an event goes to the handler of its type`() =
        runBlocking {
            val json =
                """{"eventId":"e","eventType":"sample.thing.changed","version":1,"occurredAt":"2026-12-10T00:00:00Z",""" +
                    """"source":"sample","payload":{"thingId":"t"}}"""
            assertTrue(dispatcher.dispatch(entry(json)))
            assertEquals(listOf(ThingChangedEvent("t")), received)
        }

    @Test
    fun `a type without a handler is acknowledged`() =
        runBlocking {
            assertTrue(dispatcher.dispatch(entry("""{"eventType":"sample.thing.removed","payload":{}}""")))
            assertTrue(received.isEmpty())
        }

    @Test
    fun `an entry that is not an event is rejected`() {
        runBlocking {
            assertFailsWith<RejectedEventException> { dispatcher.dispatch(mapOf("payload" to "{}")) }
            assertFailsWith<RejectedEventException> { dispatcher.dispatch(entry("not json")) }
            assertFailsWith<RejectedEventException> {
                dispatcher.dispatch(entry("""{"eventType":"sample.thing.changed","payload":{}}"""))
            }
        }
    }
}
