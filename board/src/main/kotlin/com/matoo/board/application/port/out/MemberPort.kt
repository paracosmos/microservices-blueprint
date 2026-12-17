package com.matoo.board.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/** Whether a member may still write: a withdrawn or suspended member's access token stays valid until it expires, so board checks. */
fun interface MemberPort {
    /** True for an active member, false for a withdrawn or suspended one; throws SERVICE_UNAVAILABLE when the check cannot be answered. */
    suspend fun isActive(userId: IdType): Boolean
}

/** FORBIDDEN unless [userId] is an active member. */
suspend fun MemberPort.requireActive(userId: IdType) {
    if (!isActive(userId)) throw DomainException(ErrorCode.FORBIDDEN, "not an active member")
}
