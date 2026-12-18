package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import com.matoo.user.application.port.out.LocalPasswordPort
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class LocalPasswordPersistenceAdapter(
    private val identities: UserIdentityJpaRepository,
) : LocalPasswordPort {
    override fun setFirstPassword(
        userId: IdType,
        hash: String,
        at: Instant,
    ): Boolean = identities.setFirstPassword(userId, hash, at) == 1
}
