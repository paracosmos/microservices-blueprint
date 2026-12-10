package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.port.QueryPort
import com.matoo.user.domain.model.user.User

interface UserQueryPort : QueryPort<User> {
    fun findByEmail(email: String): User?

    fun existsByEmail(email: String): Boolean

    /** Whether an active member has the admin role. */
    fun existsActiveAdmin(): Boolean

    /** Whether any member row exists, withdrawn ones included. */
    fun hasAnyUser(): Boolean

    fun restoreByUserId(userId: IdType): Int

    // userId of a withdrawn (soft-deleted) account. null for active or missing accounts.
    fun findDeletedUserIdByEmail(email: String): IdType?
}
