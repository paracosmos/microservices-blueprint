package com.matoo.user.application.port.`in`

import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.Reason
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.user.application.model.AdminMember
import com.matoo.user.application.model.MemberFilter
import com.matoo.user.application.model.MemberSort

/**
 * Member management by administrators. Every call with an actor asks the database whether the actor
 * still is an administrator (403): the role in an access token outlives a revoked one.
 */
interface AdminMemberUseCase {
    suspend fun search(
        actorId: IdType,
        filter: MemberFilter,
        page: PageQuery,
        sort: Sort<MemberSort>,
    ): Page<AdminMember>

    suspend fun get(
        actorId: IdType,
        id: IdType,
    ): AdminMember

    /** Ends the member's access and refuses sign-in until [unsuspend]. */
    suspend fun suspend(
        actorId: IdType,
        id: IdType,
        reason: Reason,
    )

    suspend fun unsuspend(
        actorId: IdType,
        id: IdType,
        reason: Reason,
    )

    /** Like the member's own withdrawal: it can be restored within the retention period. */
    suspend fun withdraw(
        actorId: IdType,
        id: IdType,
        reason: Reason,
    )

    /** What administrators changed about members and terms, newest first. */
    suspend fun audit(
        actorId: IdType,
        filter: AuditFilter,
        page: PageQuery,
    ): Page<AuditEntry>

    /** Whether the member is suspended, withdrawn or not; false for an unknown one. */
    suspend fun isSuspended(id: IdType): Boolean
}
