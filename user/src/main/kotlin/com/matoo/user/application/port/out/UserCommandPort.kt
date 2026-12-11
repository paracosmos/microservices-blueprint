package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.port.CommandPort
import com.matoo.user.domain.model.user.User
import java.time.Instant

interface UserCommandPort : CommandPort<User> {
    /** Withdraws an active member; false when there is none (unknown or already withdrawn). */
    fun deleteById(id: IdType): Boolean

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

    /** Clears the withdrawal of a member withdrawn at or after [since]; false otherwise. */
    fun restoreWithdrawn(
        userId: IdType,
        since: Instant,
    ): Boolean

    /** Deletes up to [limit] members withdrawn before [cutoff] with their rows; returns how many. Needs a transaction. */
    fun purgeWithdrawnBefore(
        cutoff: Instant,
        limit: Int,
    ): Int
}
