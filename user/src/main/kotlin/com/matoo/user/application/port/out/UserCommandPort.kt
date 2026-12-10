package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.port.CommandPort
import com.matoo.user.domain.model.user.User
import java.time.Instant

interface UserCommandPort : CommandPort<User> {
    fun deleteById(id: IdType)

    /** Gives an active member the admin role; returns the rows updated. */
    fun grantAdmin(userId: IdType): Int

    /**
     * Replaces [oldHash] with [newHash]; false if the member or hash changed meanwhile.
     * [changedAt] stamps password_changed_at; null keeps it, for a rehash of the same password.
     */
    fun updatePassword(
        userId: IdType,
        oldHash: String,
        newHash: String,
        changedAt: Instant?,
    ): Boolean
}
