package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.AdminAccount
import com.matoo.user.domain.model.user.User
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class UserPersistenceAdapter(
    private val userJpaRepository: UserJpaRepository,
    private val userMapper: UserMapper,
) : UserCommandPort,
    UserQueryPort {
    override fun save(data: User): User {
        val entity = userMapper.toEntity(user = data)
        val saved = userJpaRepository.save(entity)
        return userMapper.toDomain(saved)
    }

    override fun findByEmail(email: String): User? = userJpaRepository.findByEmail(email)?.let { userMapper.toDomain(it) }

    override fun findByIdentity(
        provider: ProviderKey,
        providerUid: String,
    ): User? = userJpaRepository.findByIdentity(provider, providerUid)?.let { userMapper.toDomain(it) }

    override fun findById(id: String): User? {
        val user = userJpaRepository.findByUserId(id)
        return user?.let { userMapper.toDomain(it) }
    }

    override fun existsByEmail(email: String): Boolean = userJpaRepository.existsByEmail(email)

    override fun findDeletedUserIdByEmail(
        email: String,
        since: Instant,
    ): IdType? = userJpaRepository.findDeletedUserIdByEmail(email, since)

    override fun grantAdmin(userId: IdType): Int = userJpaRepository.grantAdmin(userId)

    override fun updatePassword(
        userId: IdType,
        oldHash: String,
        newHash: String,
        changedAt: Instant?,
    ): Boolean =
        if (changedAt == null) {
            userJpaRepository.rehashPassword(userId, oldHash, newHash) == 1
        } else {
            userJpaRepository.updatePassword(userId, oldHash, newHash, changedAt) == 1
        }

    override fun existsActiveAdmin(): Boolean = userJpaRepository.existsByRole(AdminAccount.ROLE)

    override fun hasAnyUser(): Boolean = userJpaRepository.countIncludingDeleted() > 0

    override fun deleteById(id: IdType) {
        userJpaRepository.softDeleteById(id)
    }

    override fun restoreWithdrawn(
        userId: IdType,
        since: Instant,
    ): Boolean = userJpaRepository.restoreWithdrawn(userId, since) == 1

    override fun purgeWithdrawnBefore(
        cutoff: Instant,
        limit: Int,
    ): Int {
        val ids = userJpaRepository.lockWithdrawnBefore(cutoff, limit)
        if (ids.isEmpty()) return 0
        userJpaRepository.deleteProviders(ids)
        userJpaRepository.deletePushSubscriptions(ids)
        userJpaRepository.deleteConsents(ids)
        return userJpaRepository.deleteWithdrawn(ids, cutoff)
    }
}
