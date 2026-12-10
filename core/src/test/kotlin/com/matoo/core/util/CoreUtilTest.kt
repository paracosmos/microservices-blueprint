package com.matoo.core.util

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoreUtilTest {
    @Test
    fun `ids are UUIDv7 strings that sort by creation time`() {
        val before = System.currentTimeMillis()
        val id = CoreUtil.generateId()
        val uuid = UUID.fromString(id)

        assertEquals(36, id.length)
        assertEquals(id, id.lowercase())
        assertEquals(7, uuid.version())
        assertEquals(2, uuid.variant())
        val millis = uuid.mostSignificantBits ushr 16
        assertTrue(millis in before..System.currentTimeMillis())

        val earlier = CoreUtil.generateId()
        Thread.sleep(2)
        assertTrue(earlier < CoreUtil.generateId())
    }

    @Test
    fun `ids do not repeat`() {
        val ids = List(10_000) { CoreUtil.generateId() }
        assertEquals(ids.size, ids.toSet().size)
    }
}
