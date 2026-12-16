package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.SealedTotp
import com.matoo.user.application.model.TotpRecord
import com.matoo.user.application.model.TotpSecret

/** The second-factor columns of users and the table mfa_recovery_codes. Writes need a transaction. */
interface UserTotpPort {
    /** The active member's TOTP and unused recovery codes; null when there is no such member. */
    fun find(userId: IdType): TotpRecord?

    /** Turns TOTP on with its first used [step] when it is off; false when not active or already on. */
    fun enable(
        userId: IdType,
        secret: TotpSecret,
        step: Long,
    ): Boolean

    /** Turns TOTP off; false when not active or already off. */
    fun disable(userId: IdType): Boolean

    /** Records [step] when it is later than the last used one (one conditional update); false otherwise. */
    fun spendStep(
        userId: IdType,
        step: Long,
    ): Boolean

    /** Locks the row of an active member with TOTP on; false when there is none. */
    fun lockEnabled(userId: IdType): Boolean

    /** Deletes the member's recovery codes and stores [hashes] as new unused ones. */
    fun replaceRecoveryCodes(
        userId: IdType,
        hashes: List<String>,
    )

    /** Marks the unused recovery code with this hash as used; false when there is none. */
    fun spendRecoveryCode(
        userId: IdType,
        hash: String,
    ): Boolean

    /** Up to [limit] members, by id after [after], whose secret was sealed with a key other than [keyVersion]. */
    fun sealedWithOtherKeys(
        keyVersion: Short,
        after: String,
        limit: Int,
    ): List<SealedTotp>

    /** Replaces [old] with [new] when the member's secret is still [old]. */
    fun reseal(
        userId: IdType,
        old: TotpSecret,
        new: TotpSecret,
    ): Boolean
}
