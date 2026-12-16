package com.matoo.board.testsupport

import com.matoo.board.application.port.out.MemberPort
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/** Every id is an active member except [WITHDRAWN]; [DOWN] behaves as if user cannot answer. */
class FakeMemberPort : MemberPort {
    override suspend fun isActive(userId: String): Boolean =
        when (userId) {
            WITHDRAWN -> false
            DOWN -> throw DomainException(ErrorCode.SERVICE_UNAVAILABLE)
            else -> true
        }

    companion object {
        const val WITHDRAWN = "withdrawn"
        const val DOWN = "user-down"
    }
}
