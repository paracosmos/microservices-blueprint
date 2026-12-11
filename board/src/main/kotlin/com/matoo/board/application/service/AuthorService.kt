package com.matoo.board.application.service

import com.matoo.board.application.model.AuthorSnapshot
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
        require(snapshot.version >= 1) { "version must be positive: ${snapshot.version}" }
        val nickname = snapshot.nickname
        when (snapshot.status) {
            MemberStatus.DELETED -> require(nickname == null) { "a purged member keeps no nickname" }
            else -> require(nickname != null) { "a ${snapshot.status.value} member needs a nickname" }
        }
        require(nickname == null || nickname.codePointCount(0, nickname.length) <= MAX_NICKNAME) {
            "nickname longer than $MAX_NICKNAME characters"
        }
        return txExecutor.tx { authorProfilePort.apply(snapshot) }
    }

    override suspend fun nicknames(userIds: Collection<String>): Map<String, String> {
        val distinct = userIds.toSet()
        if (distinct.isEmpty()) return emptyMap()
        return txExecutor.readTx { authorProfilePort.nicknames(distinct) }
    }
}
