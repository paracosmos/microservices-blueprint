package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.port.CommandPort
import com.matoo.user.application.model.PasswordReset
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.User
import java.time.Instant

/** Every change of a member's public profile also records a member snapshot for other services, in the same transaction. */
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

    /**
     * Replaces [oldHash] with [newHash] for a member who proved the email with a mailed code, which also verifies it.
     * An email not verified before may have been registered by someone else, so its linked providers go; TOTP stays.
     * Null when the member is suspended, or the member or hash changed meanwhile. Needs a transaction.
     */
    fun resetPassword(
        userId: IdType,
        oldHash: String,
        newHash: String,
        at: Instant,
    ): PasswordReset?

    /** Stamps email_verified_at with [at] if empty; false when not an active member. Needs a transaction. */
    fun verifyEmail(
        userId: IdType,
        at: Instant,
    ): Boolean

    /** Locks the active member's row until the transaction ends; false when there is none. Needs a transaction. */
    fun lockActive(userId: IdType): Boolean

    /** Deletes the member's identity of [provider]; false when there was none. Needs a transaction. */
    fun unlinkIdentity(
        userId: IdType,
        provider: ProviderKey,
    ): Boolean

    /** Clears the withdrawal of a member withdrawn at or after [since] and not suspended; false otherwise. */
    fun restoreWithdrawn(
        userId: IdType,
        since: Instant,
    ): Boolean

    /**
     * Sets the nickname and language of an active member, null keeps one, and records a new nickname; false when there is
     * no such member. Needs a transaction.
     */
    fun updateProfile(
        userId: IdType,
        nickname: String?,
        locale: SupportedLocale?,
    ): Boolean

    /**
     * Records the current snapshot of up to [limit] members after [after] (null: from the first), in id
     * order and withdrawn ones too; returns the last id, or null when none is left. Needs a transaction.
     */
    fun republishAfter(
        after: IdType?,
        limit: Int,
    ): IdType?

    /** Deletes up to [limit] members withdrawn before [cutoff] with their rows; returns how many. Needs a transaction. */
    fun purgeWithdrawnBefore(
        cutoff: Instant,
        limit: Int,
    ): Int
}
