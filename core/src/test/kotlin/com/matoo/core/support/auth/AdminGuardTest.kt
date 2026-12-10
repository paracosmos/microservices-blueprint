package com.matoo.core.support.auth

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AdminGuardTest {
    private fun refusal(
        userId: String?,
        role: String?,
    ) = assertFailsWith<DomainException> { AdminGuard.requireAdmin(userId, role) }.errorCode

    @Test
    fun `an admin passes with its id`() {
        assertEquals("a-1", AdminGuard.requireAdmin("a-1", "admin"))
    }

    @Test
    fun `no user is 401`() {
        assertEquals(ErrorCode.UNAUTHORIZED, refusal(null, "admin"))
        assertEquals(ErrorCode.UNAUTHORIZED, refusal(" ", "admin"))
    }

    @Test
    fun `any other role is 403`() {
        listOf(null, "", "Admin", "member").forEach { assertEquals(ErrorCode.FORBIDDEN, refusal("u-1", it), it.toString()) }
    }
}
