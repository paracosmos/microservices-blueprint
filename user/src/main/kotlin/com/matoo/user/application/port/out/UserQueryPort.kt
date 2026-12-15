package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.port.QueryPort
import com.matoo.user.application.model.TotpRecord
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

    /** The active member's email and sealed TOTP secret; null when there is none. */
    fun findTotp(userId: IdType): TotpRecord?

    fun existsByEmail(email: String): Boolean

    /** Whether an active member has the admin role. */
    fun existsActiveAdmin(): Boolean

    /** Whether any member row exists, withdrawn ones included. */
    fun hasAnyUser(): Boolean

    /** userId of an account withdrawn at or after [since]; null for active, missing or older ones. */
    fun findDeletedUserIdByEmail(
        email: String,
        since: Instant,
    ): IdType?
}
