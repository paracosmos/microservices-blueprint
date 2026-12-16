package com.matoo.user.application.port.`in`

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.SealedTotp
import com.matoo.user.application.model.TotpRecord
import com.matoo.user.application.model.TotpSecret

/** Stores the second factor the auth module checks; auth seals the secrets and hashes the recovery codes. */
interface TotpUseCase {
    /** The active member's TOTP state, or null when missing or withdrawn. */
    suspend fun find(userId: IdType): TotpRecord?

    /** Turns TOTP on with its first used step and the recovery code hashes, at once; false when not active or on. */
    suspend fun enable(
        userId: IdType,
        secret: TotpSecret,
        step: Long,
        recoveryHashes: List<String>,
    ): Boolean

    /** Turns TOTP off and deletes the recovery codes; false when not active or off. */
    suspend fun disable(userId: IdType): Boolean

    /** Accepts a step once and never an earlier one (RFC 6238 section 5.2). */
    suspend fun spendStep(
        userId: IdType,
        step: Long,
    ): Boolean

    /** Spends an unused recovery code by its hash. */
    suspend fun spendRecoveryCode(
        userId: IdType,
        hash: String,
    ): Boolean

    /** Replaces the recovery codes; false while TOTP is off. */
    suspend fun replaceRecoveryCodes(
        userId: IdType,
        hashes: List<String>,
    ): Boolean

    /** One batch of members whose secret another key version sealed. */
    suspend fun sealedWithOtherKeys(
        keyVersion: Short,
        after: String,
        limit: Int,
    ): List<SealedTotp>

    /** Stores a secret sealed again with the current key, unless it changed meanwhile. */
    suspend fun reseal(
        userId: IdType,
        old: TotpSecret,
        new: TotpSecret,
    ): Boolean
}
