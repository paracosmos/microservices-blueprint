package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import java.time.Instant

/** The first password of a member who signed up with a provider. */
fun interface LocalPasswordPort {
    /**
     * Stores [hash] as the first password of an active, unsuspended member without one, and stamps email_verified_at
     * with [at] if empty; false otherwise. Needs a transaction.
     */
    fun setFirstPassword(
        userId: IdType,
        hash: String,
        at: Instant,
    ): Boolean
}
