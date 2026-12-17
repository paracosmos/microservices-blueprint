package com.matoo.user.application.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MemberChangeTest {
    private val now: Instant = Instant.EPOCH
    private val actor = member("a", role = "admin")

    private fun member(
        id: String,
        role: String? = null,
    ) = AdminMember(id, "$id@example.com", id, role, false, now)

    private fun refusal(
        change: MemberChange,
        by: AdminMember?,
        target: AdminMember?,
    ) = assertFailsWith<DomainException>("$change") { change.isNeeded(by, target) }.errorCode

    @Test
    fun `only a current admin changes members`() {
        val former = listOf(null, member("a"), actor.copy(suspendedAt = now), actor.copy(withdrawnAt = now))
        for (change in MemberChange.entries) {
            for (by in former) assertEquals(ErrorCode.FORBIDDEN, refusal(change, by, member("m")))
            assertEquals(ErrorCode.NOT_FOUND, refusal(change, actor, null))
            assertEquals(ErrorCode.CONFLICT, refusal(change, actor, actor))
        }
        for (change in listOf(MemberChange.SUSPEND, MemberChange.WITHDRAW)) {
            assertEquals(ErrorCode.CONFLICT, refusal(change, actor, member("b", role = "admin")))
        }
    }

    @Test
    fun `a change depends on the state of the member`() {
        val suspended = member("m").copy(suspendedAt = now)
        val both = suspended.copy(withdrawnAt = now)
        assertEquals(MemberStatus.WITHDRAWN, both.status)
        // Suspend, unsuspend, withdraw; null: not found.
        val expected =
            mapOf(
                member("m") to listOf(true, false, true),
                suspended to listOf(false, true, true),
                member("m").copy(withdrawnAt = now) to listOf(null, false, null),
                both to listOf(null, true, null),
            )
        for ((target, answers) in expected) {
            MemberChange.entries.zip(answers).forEach { (change, answer) ->
                if (answer == null) {
                    assertEquals(ErrorCode.NOT_FOUND, refusal(change, actor, target))
                } else {
                    assertEquals(answer, change.isNeeded(actor, target), "$change of ${target.status}")
                }
            }
        }
    }
}
