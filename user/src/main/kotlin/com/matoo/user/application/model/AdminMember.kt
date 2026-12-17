package com.matoo.user.application.model

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.exception.requireStatus
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.SearchText
import com.matoo.user.domain.model.user.AdminAccount
import java.time.Instant

/** A member as administrators see it, withdrawn ones included. */
data class AdminMember(
    val id: IdType,
    val email: String,
    val nickname: String,
    val role: String?,
    val emailVerified: Boolean,
    val createdAt: Instant,
    val suspendedAt: Instant? = null,
    val withdrawnAt: Instant? = null,
) {
    /** Withdrawn wins over suspended. */
    val status: MemberStatus
        get() =
            when {
                withdrawnAt != null -> MemberStatus.WITHDRAWN
                suspendedAt != null -> MemberStatus.SUSPENDED
                else -> MemberStatus.ACTIVE
            }

    /** Whether the member may act as an administrator now. */
    val isActingAdmin: Boolean get() = role == AdminAccount.ROLE && status == MemberStatus.ACTIVE
}

enum class MemberStatus {
    ACTIVE,
    SUSPENDED,
    WITHDRAWN,
    ;

    val value: String get() = name.lowercase()
}

/** Which members to list; null matches all. */
data class MemberFilter(
    /** Part of the email or the nickname. */
    val text: SearchText? = null,
    val status: MemberStatus? = null,
    val role: String? = null,
    /** When the member signed up. */
    val period: DateRange = DateRange.ALL,
)

enum class MemberSort {
    CREATED_AT,
}

/** What an administrator does to a member; [action] is the action in the audit log. */
enum class MemberChange(
    val action: String,
) {
    SUSPEND("member.suspend"),
    UNSUSPEND("member.unsuspend"),
    WITHDRAW("member.withdraw"),
    ;

    /**
     * Whether [actor] has this change of [target] still to make; false when the member already is in
     * that state. Throws when the change is refused.
     */
    fun isNeeded(
        actor: AdminMember?,
        target: AdminMember?,
    ): Boolean {
        actor.requireActingAdmin()
        val member = target.orNotFound()
        requireStatus(actor?.id != member.id, ErrorCode.CONFLICT) { "an admin cannot change their own account here" }
        if (this == UNSUSPEND) return member.suspendedAt != null
        requireStatus(member.withdrawnAt == null, ErrorCode.NOT_FOUND) { "Not Found" }
        requireStatus(member.role == null, ErrorCode.CONFLICT) { "revoke the admin role first" }
        return this == WITHDRAW || member.suspendedAt == null
    }
}

/** 403 unless the member may act as an administrator now. */
fun AdminMember?.requireActingAdmin() {
    requireStatus(this != null && isActingAdmin, ErrorCode.FORBIDDEN) { "Admins only" }
}
