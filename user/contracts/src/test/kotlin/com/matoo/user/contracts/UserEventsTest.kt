package com.matoo.user.contracts

import com.matoo.core.event.EventSerde
import kotlin.test.Test
import kotlin.test.assertEquals

/** The names and JSON on the wire; the Rust services test against the same samples. */
class UserEventsTest {
    private fun sample(name: String) = checkNotNull(javaClass.getResource("/samples/$name.json")).readText().trim()

    @Test
    fun `the names stay as published`() {
        assertEquals("user", UserEvents.SOURCE)
        assertEquals("user.events", UserEvents.STREAM)
        assertEquals(listOf("user.member.changed"), UserEventTopic.entries.map { it.value })
        assertEquals(listOf("active", "withdrawn", "deleted"), MemberStatus.entries.map { it.value })
        assertEquals(MemberStatus.WITHDRAWN, MemberStatus.of("withdrawn"))
    }

    @Test
    fun `the payloads match the samples`() {
        val samples =
            mapOf(
                "member_changed" to MemberChangedEvent("u1", "kim", "https://photos.example.com/avatars/1?v=1", MemberStatus.ACTIVE, 1),
                "member_deleted" to MemberChangedEvent("u1", null, null, MemberStatus.DELETED, 3),
            )
        for ((name, event) in samples) {
            assertEquals(sample(name), EventSerde.serialize(event))
            assertEquals(event, EventSerde.deserialize(sample(name), MemberChangedEvent::class.java))
        }
    }

    @Test
    fun `an event from before the photo is read without one`() {
        val earlier = """{"userId":"u1","nickname":"kim","status":"active","version":1}"""
        assertEquals(
            MemberChangedEvent("u1", "kim", null, MemberStatus.ACTIVE, 1),
            EventSerde.deserialize(earlier, MemberChangedEvent::class.java),
        )
    }
}
