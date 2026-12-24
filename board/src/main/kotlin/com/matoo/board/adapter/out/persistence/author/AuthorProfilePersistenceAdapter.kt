package com.matoo.board.adapter.out.persistence.author

import com.matoo.board.application.model.AuthorSnapshot
import com.matoo.board.application.port.out.AuthorProfilePort
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class AuthorProfilePersistenceAdapter(
    private val repository: MemberProfileJpaRepository,
) : AuthorProfilePort {
    // Insert first: a racing first copy makes it wait and answer 0, and the update then compares versions.
    override fun apply(snapshot: AuthorSnapshot): Boolean {
        val at = Instant.now()
        val status = snapshot.status.value
        return repository.insertIfAbsent(snapshot.userId, snapshot.nickname, snapshot.avatarUrl, status, snapshot.version, at) == 1 ||
            repository.updateIfOlder(snapshot.userId, snapshot.nickname, snapshot.avatarUrl, status, snapshot.version, at) == 1
    }
}
