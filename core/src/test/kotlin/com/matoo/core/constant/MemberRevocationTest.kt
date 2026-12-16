package com.matoo.core.constant

import kotlin.test.Test
import kotlin.test.assertEquals

class MemberRevocationTest {
    @Test
    fun `the key is the prefix and the id and the entry outlives the token`() {
        assertEquals("auth:deny:m1", MemberRevocation.key("m1"))
        assertEquals(1020L, MemberRevocation.ttlSecs(900))
        assertEquals("auth:reset-hold:m1", MemberRevocation.resetHoldKey("m1"))
        assertEquals("auth:member-lock:m1", MemberRevocation.lockKey("m1"))
    }
}
