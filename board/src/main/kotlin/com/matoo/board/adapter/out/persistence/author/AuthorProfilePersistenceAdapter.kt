package com.matoo.board.adapter.out.persistence.author

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.port.out.AuthorProfilePort
import com.matoo.core.event.dto.MemberStatus
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class AuthorProfilePersistenceAdapter(
    private val repository: MemberProfileJpaRepository,
) : AuthorProfilePort {
    // Two first copies of one member racing each other: the loser hits the primary key and is retried.
    override fun apply(snapshot: AuthorSnapshot): Boolean {
        val at = Instant.now()
        val status = snapshot.status.value
        return repository.updateIfOlder(snapshot.userId, snapshot.nickname, status, snapshot.version, at) == 1 ||
            repository.insertIfAbsent(snapshot.userId, snapshot.nickname, status, snapshot.version, at) == 1
    }

    override fun nicknames(userIds: Collection<String>): Map<String, String> =
        repository
            .findByUserIdInAndStatus(userIds, MemberStatus.ACTIVE.value)
            .mapNotNull { row -> row.nickname?.let { row.userId to it } }
            .toMap()
}
