package com.matoo.user.support

import com.matoo.core.constant.IdType
import com.matoo.user.application.port.out.SessionPort

/** Records the calls in order; a call named in [down] fails. */
class RecordingSessions(
    vararg val down: String,
) : SessionPort {
    val calls = mutableListOf<String>()

    private fun call(name: String) {
        check(name !in down) { "store down" }
        calls += name
    }

    override suspend fun endAll(memberId: IdType) = call("end")

    override suspend fun revokeAccess(memberId: IdType) = call("revoke")

    override suspend fun reinstateAccess(memberId: IdType) = call("reinstate")

    override suspend fun holdNewSignInMethods(memberId: IdType) = call("hold")

    override suspend fun resetSignInFailures(email: String) = call("reset")

    override suspend fun lock(memberId: IdType): String = "token"

    override suspend fun unlock(
        memberId: IdType,
        token: String,
    ) = Unit
}
