package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType

/** The member's sign-in sessions, kept by the auth module. */
fun interface SessionPort {
    /** Ends every session of [memberId]; throws when the store cannot answer. */
    suspend fun endAll(memberId: IdType)
}
