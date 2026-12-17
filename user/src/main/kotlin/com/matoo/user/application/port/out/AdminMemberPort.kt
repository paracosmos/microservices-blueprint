package com.matoo.user.application.port.out

import com.matoo.core.constant.IdType
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.user.application.model.AdminMember
import com.matoo.user.application.model.MemberFilter
import com.matoo.user.application.model.MemberSort
import java.time.Instant

/** Members for administrators, withdrawn ones included. Blocking; call inside a transaction block. */
interface AdminMemberPort {
    fun find(id: IdType): AdminMember?

    fun search(
        filter: MemberFilter,
        page: PageQuery,
        sort: Sort<MemberSort>,
    ): Page<AdminMember>

    /** The members with [ids], locked in id order until the transaction ends. */
    fun lock(ids: Set<IdType>): List<AdminMember>

    /** Suspends the member since [at], or lifts the suspension when null. */
    fun setSuspended(
        id: IdType,
        at: Instant?,
    )
}
