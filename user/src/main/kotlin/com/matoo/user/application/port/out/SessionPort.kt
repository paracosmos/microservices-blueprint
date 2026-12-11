package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType

/** The member's sign-in sessions and access tokens: what withdrawal and restore change. Each throws when its store cannot answer. */
interface SessionPort {
    /** Ends every refresh session of [memberId]. */
    suspend fun endAll(memberId: IdType)

    /** Makes board refuse the member's unexpired access tokens. */
    suspend fun revokeAccess(memberId: IdType)

    /** Undoes [revokeAccess]. */
    suspend fun reinstateAccess(memberId: IdType)
}
