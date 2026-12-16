package com.matoo.board.contracts

import com.matoo.core.event.EventSerde
import kotlin.test.Test
import kotlin.test.assertEquals

/** The names and JSON on the wire; the Rust services test against the same samples. */
class BoardEventsTest {
    private fun sample(name: String) = checkNotNull(javaClass.getResource("/samples/$name.json")).readText().trim()

    @Test
    fun `the names stay as published`() {
        assertEquals("board", BoardEvents.SOURCE)
        assertEquals("board.events", BoardEvents.STREAM)
        assertEquals(listOf("board.comment.created", "board.post.changed"), BoardEventTopic.entries.map { it.value })
    }

    @Test
    fun `the payloads match the samples`() {
        val samples =
            mapOf(
                "comment_created" to CommentCreatedEvent("p1", "c1", "u1", "u2"),
                "post_changed" to PostChangedEvent("p1"),
            )
        for ((name, event) in samples) {
            assertEquals(sample(name), EventSerde.serialize(event))
            assertEquals(event, EventSerde.deserialize(sample(name), event.javaClass))
        }
    }
}
