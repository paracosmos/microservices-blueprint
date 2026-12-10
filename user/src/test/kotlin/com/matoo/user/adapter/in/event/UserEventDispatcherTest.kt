package com.matoo.user.adapter.`in`.event

import com.matoo.core.event.AbstractTopicHandler
import com.matoo.core.event.EventHandler
import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.dto.CommentCreatedEvent
import com.matoo.core.event.dto.UserEventTopic
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class UserEventDispatcherTest {
    private val received = mutableListOf<CommentCreatedEvent>()
    private val dispatcher =
        UserEventDispatcher(
            listOf(
                object : AbstractTopicHandler<CommentCreatedEvent>(
                    UserEventTopic.COMMENT_CREATED.value,
                    CommentCreatedEvent::class.java,
                    EventHandler { received.add(it) },
                ) {},
            ),
        )

    private fun entry(json: String) = mapOf("event" to json)

    @Test
    fun `an event goes to the handler of its type`() =
        runBlocking {
            val json =
                """{"eventId":"e","eventType":"board.comment.created","version":1,"occurredAt":"2026-12-10T00:00:00Z",""" +
                    """"source":"board","payload":{"postId":"p","commentId":"c","postAuthorId":"a","commenterId":"u"}}"""
            assertTrue(dispatcher.dispatch(entry(json)))
            assertEquals(listOf(CommentCreatedEvent("p", "c", "a", "u")), received)
        }

    @Test
    fun `a type without a handler is acknowledged`() =
        runBlocking {
            assertTrue(dispatcher.dispatch(entry("""{"eventType":"board.post.created","payload":{}}""")))
            assertTrue(received.isEmpty())
        }

    @Test
    fun `an entry that is not an event is rejected`() {
        runBlocking {
            assertFailsWith<RejectedEventException> { dispatcher.dispatch(mapOf("payload" to "{}")) }
            assertFailsWith<RejectedEventException> { dispatcher.dispatch(entry("not json")) }
            assertFailsWith<RejectedEventException> {
                dispatcher.dispatch(entry("""{"eventType":"board.comment.created","payload":{"postId":"p"}}"""))
            }
        }
    }
}
