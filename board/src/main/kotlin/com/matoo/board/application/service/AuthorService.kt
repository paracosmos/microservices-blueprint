package com.matoo.board.application.service

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.model.InvalidSnapshotException
import com.matoo.board.application.port.`in`.AuthorUseCase
import com.matoo.board.application.port.out.AuthorProfilePort
import com.matoo.core.event.dto.MemberStatus
import com.matoo.core.support.transaction.TxExecutor
import org.springframework.stereotype.Service

@Service
class AuthorService(
    private val authorProfilePort: AuthorProfilePort,
    private val txExecutor: TxExecutor,
) : AuthorUseCase {
    companion object {
        /** The longest nickname user accepts. */
        const val MAX_NICKNAME = 50
    }

    override suspend fun apply(snapshot: AuthorSnapshot): Boolean {
        invalidReason(snapshot)?.let { throw InvalidSnapshotException(it) }
        return txExecutor.tx { authorProfilePort.apply(snapshot) }
    }

    private fun invalidReason(snapshot: AuthorSnapshot): String? {
        val nickname = snapshot.nickname
        return when {
            snapshot.version < 1 -> "version must be positive: ${snapshot.version}"

            snapshot.status == MemberStatus.DELETED && nickname != null -> "a purged member keeps no nickname"

            snapshot.status != MemberStatus.DELETED && nickname == null -> "a ${snapshot.status.value} member needs a nickname"

            nickname != null && nickname.codePointCount(
                0,
                nickname.length,
            ) > MAX_NICKNAME -> "nickname longer than $MAX_NICKNAME characters"

            else -> null
        }
    }

    override suspend fun nicknames(userIds: Collection<String>): Map<String, String> {
        val distinct = userIds.toSet()
        if (distinct.isEmpty()) return emptyMap()
        return txExecutor.readTx { authorProfilePort.nicknames(distinct) }
    }
}
