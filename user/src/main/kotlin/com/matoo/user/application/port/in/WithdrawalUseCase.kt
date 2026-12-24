package com.matoo.user.application.port.`in`

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.Restorable

/** Withdrawal keeps the member restorable for the retention; the purge then deletes it. */
interface WithdrawalUseCase {
    /** Withdraws an active member and ends its sessions. */
    suspend fun withdraw(userId: IdType)

    /** Ends old sessions, then restores a member withdrawn within the retention; false otherwise. */
    suspend fun restore(userId: IdType): Boolean

    /** The member with [email] withdrawn within the retention, or null. */
    suspend fun findRestorable(email: String): Restorable?

    /** Deletes members withdrawn before the retention, in batches, then the photos they uploaded; returns how many members. */
    suspend fun purgeWithdrawn(): Int
}
