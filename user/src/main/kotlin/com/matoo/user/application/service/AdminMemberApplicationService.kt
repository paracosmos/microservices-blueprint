package com.matoo.user.application.service

import com.matoo.core.audit.AuditEntry
import com.matoo.core.audit.AuditFilter
import com.matoo.core.audit.AuditPort
import com.matoo.core.audit.Reason
import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.orNotFound
import com.matoo.core.support.query.Page
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.AdminMember
import com.matoo.user.application.model.MemberChange
import com.matoo.user.application.model.MemberFilter
import com.matoo.user.application.model.MemberSort
import com.matoo.user.application.model.MemberStatus
import com.matoo.user.application.model.requireActingAdmin
import com.matoo.user.application.port.`in`.AdminMemberUseCase
import com.matoo.user.application.port.out.AdminMemberPort
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserCommandPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class AdminMemberApplicationService(
    private val members: AdminMemberPort,
    private val userCommandPort: UserCommandPort,
    private val auditPort: AuditPort,
    private val sessionPort: SessionPort,
    private val changes: MemberChangeLock,
    private val txExecutor: TxExecutor,
    // Application-lifetime scope (BackgroundTasks).
    private val scope: CoroutineScope,
) : AdminMemberUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    override suspend fun search(
        actorId: IdType,
        filter: MemberFilter,
        page: PageQuery,
        sort: Sort<MemberSort>,
    ): Page<AdminMember> = asAdmin(actorId) { members.search(filter, page, sort) }

    override suspend fun get(
        actorId: IdType,
        id: IdType,
    ): AdminMember = asAdmin(actorId) { members.find(id).orNotFound() }

    override suspend fun audit(
        actorId: IdType,
        filter: AuditFilter,
        page: PageQuery,
    ): Page<AuditEntry> = asAdmin(actorId) { auditPort.find(filter, page) }

    override suspend fun isSuspended(id: IdType): Boolean = txExecutor.readTx { members.find(id) }?.suspendedAt != null

    override suspend fun suspend(
        actorId: IdType,
        id: IdType,
        reason: Reason,
    ) = shutOut(actorId, id, MemberChange.SUSPEND, reason)

    override suspend fun withdraw(
        actorId: IdType,
        id: IdType,
        reason: Reason,
    ) = shutOut(actorId, id, MemberChange.WITHDRAW, reason)

    override suspend fun unsuspend(
        actorId: IdType,
        id: IdType,
        reason: Reason,
    ) = change(id) {
        val change = MemberChange.UNSUSPEND
        val before = pending(actorId, id, change)
        if (before == null) {
            // An earlier call may have lifted the suspension and failed to reinstate.
            changes.reinstateIfActive(id, "member not suspended") { isActive(id) }
            return@change
        }
        // Sessions the suspension failed to end must not come back.
        changes.orUnavailable("sessions could not be ended") { sessionPort.endAll(id) }
        apply(actorId, id, change, reason)
        if (before.withdrawnAt == null) changes.reinstateQuietly(id, "suspension lifted")
    }

    /** Its own job: a request dropped midway must not skip the steps after the change. */
    private suspend fun change(
        id: IdType,
        steps: suspend () -> Unit,
    ) = scope.async { changes.oneChangeAtATime(id, steps) }.await()

    private suspend fun isActive(id: IdType): Boolean = txExecutor.readTx { members.find(id) }?.status == MemberStatus.ACTIVE

    /** Access goes first, so a failure never leaves a changed member whose tokens still work. */
    private suspend fun shutOut(
        actorId: IdType,
        id: IdType,
        change: MemberChange,
        reason: Reason,
    ) = change(id) {
        pending(actorId, id, change) ?: return@change
        changes.orUnavailable("access could not be revoked") { sessionPort.revokeAccess(id) }
        applyOrReinstate(actorId, id, change, reason)
        // Refresh already refuses the member.
        changes.quietly("member shut out; sessions not ended") { sessionPort.endAll(id) }
    }

    /** The member before [change], or null when there is nothing left to change. */
    private suspend fun pending(
        actorId: IdType,
        id: IdType,
        change: MemberChange,
    ): AdminMember? =
        txExecutor.readTx {
            val target = members.find(id)
            target.takeIf { change.isNeeded(members.find(actorId), target) }
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun applyOrReinstate(
        actorId: IdType,
        id: IdType,
        change: MemberChange,
        reason: Reason,
    ) {
        try {
            apply(actorId, id, change, reason)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            changes.reinstateIfActive(id, "member not changed") { isActive(id) }
            throw e
        }
    }

    /** Asks again with both rows locked, then changes the member and records it in one transaction. */
    private suspend fun apply(
        actorId: IdType,
        id: IdType,
        change: MemberChange,
        reason: Reason,
    ) {
        txExecutor.tx {
            val locked = members.lock(setOf(actorId, id)).associateBy { it.id }
            if (!change.isNeeded(locked[actorId], locked[id])) return@tx
            val entry = AuditEntry(actorId, change.action, id, mapOf("reason" to reason.value))
            when (change) {
                MemberChange.SUSPEND -> members.setSuspended(id, entry.createdAt)
                MemberChange.UNSUSPEND -> members.setSuspended(id, null)
                MemberChange.WITHDRAW -> if (!userCommandPort.deleteById(id)) throw DomainException(ErrorCode.NOT_FOUND)
            }
            auditPort.append(entry)
        }
        log.info("member changed by an admin: admin_id={} user_id={} action={}", actorId, id, change.action)
    }

    private suspend fun <T> asAdmin(
        actorId: IdType,
        read: () -> T,
    ): T =
        txExecutor.readTx {
            members.find(actorId).requireActingAdmin()
            read()
        }
}
