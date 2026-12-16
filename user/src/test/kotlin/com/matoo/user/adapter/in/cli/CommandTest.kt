package com.matoo.user.adapter.`in`.cli

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CommandTest {
    @AfterEach
    fun clear() {
        System.clearProperty("app.command")
    }

    @Test
    fun `no argument or an option serves`() {
        assertNull(Command.select(emptyArray()))
        assertNull(Command.select(arrayOf("--server.port=0")))
        assertNull(Command.current())
    }

    @Test
    fun `the purge command is selected and an unknown word is refused`() {
        assertEquals(Command.PURGE_WITHDRAWN, Command.select(arrayOf("purge-withdrawn", "--spring.profiles.active=k8s")))
        assertEquals(Command.PURGE_WITHDRAWN, Command.current())
        assertFailsWith<IllegalArgumentException> { Command.select(arrayOf("purge")) }
    }
}
