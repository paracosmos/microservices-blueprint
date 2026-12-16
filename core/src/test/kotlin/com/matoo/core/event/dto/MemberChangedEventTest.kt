package com.matoo.core.event.dto

import com.matoo.core.event.EventSerde
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class MemberChangedEventTest {
    @Test
    fun `the wire format matches the Rust services`() {
        val json = EventSerde.serialize(MemberChangedEvent("u-1", null, MemberStatus.DELETED, 7))

        assertEquals("""{"userId":"u-1","nickname":null,"status":"deleted","version":7}""", json)
        assertEquals(
            MemberChangedEvent("u-1", "kim", MemberStatus.ACTIVE, 2),
            EventSerde.deserialize("""{"userId":"u-1","nickname":"kim","status":"active","version":2}""", MemberChangedEvent::class.java),
        )
        assertEquals(MemberStatus.WITHDRAWN, MemberStatus.of("withdrawn"))
    }
}
