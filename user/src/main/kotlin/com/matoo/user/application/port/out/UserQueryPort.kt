package com.matoo.user.application.port.out

import com.matoo.core.port.QueryPort
import com.matoo.user.application.model.Restorable
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.User
import java.time.Instant

interface UserQueryPort : QueryPort<User> {
    fun findByEmail(email: String): User?

    /** The active member linked to this provider account. */
    fun findByIdentity(
        provider: ProviderKey,
        providerUid: String,
    ): User?

    fun existsByEmail(email: String): Boolean

    /** Whether an active member who is not suspended has the admin role. */
    fun existsActiveAdmin(): Boolean

    /** Whether any member row exists, withdrawn ones included. */
    fun hasAnyUser(): Boolean

    /** The account withdrawn at or after [since]; null for active, suspended, missing or older ones. */
    fun findRestorable(
        email: String,
        since: Instant,
    ): Restorable?
}
