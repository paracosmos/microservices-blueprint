package com.matoo.user.application.port.`in`

import com.matoo.core.constant.IdType

/** Withdrawal keeps the member restorable for the retention; the purge then deletes it. */
interface WithdrawalUseCase {
    /** Withdraws an active member and ends its sessions. */
    suspend fun withdraw(userId: IdType)

    /** Restores a member withdrawn within the retention; false otherwise. */
    suspend fun restore(userId: IdType): Boolean

    /** Deletes members withdrawn before the retention, in batches; returns how many. */
    suspend fun purgeWithdrawn(): Int
}
