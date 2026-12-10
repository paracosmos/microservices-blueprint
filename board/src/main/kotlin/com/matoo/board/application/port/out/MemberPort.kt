package com.matoo.board.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/** Asks user whether a member may still write; a withdrawn member's token stays valid until it expires. */
fun interface MemberPort {
    /** True for an active member, false for an unknown or withdrawn one; throws SERVICE_UNAVAILABLE when user cannot answer. */
    suspend fun isActive(userId: IdType): Boolean
}

/** FORBIDDEN unless [userId] is an active member. */
suspend fun MemberPort.requireActive(userId: IdType) {
    if (!isActive(userId)) throw DomainException(ErrorCode.FORBIDDEN, "not an active member")
}
