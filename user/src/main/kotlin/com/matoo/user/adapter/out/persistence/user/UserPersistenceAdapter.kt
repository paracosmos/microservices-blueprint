package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.constant.IdType
import com.matoo.user.adapter.out.persistence.notification.NotificationJpaRepository
import com.matoo.user.application.model.PasswordReset
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.AdminAccount
import com.matoo.user.domain.model.user.User
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class UserPersistenceAdapter(
    private val userJpaRepository: UserJpaRepository,
    private val userMapper: UserMapper,
    private val memberEvents: MemberEventRecorder,
    private val memberEventJpaRepository: MemberEventJpaRepository,
    private val identities: UserIdentityJpaRepository,
    private val recoveryCodes: MfaRecoveryCodeJpaRepository,
    private val notifications: NotificationJpaRepository,
) : UserCommandPort,
    UserQueryPort {
    override fun save(data: User): User {
        val entity = userMapper.toEntity(user = data)
        memberEventJpaRepository.lock(data.userId)
        val before = memberEventJpaRepository.findProfile(data.userId)
        val photo = memberEvents.photoUrl(data.userId)
        val saved = userJpaRepository.save(entity)
        userJpaRepository.flush()
        // A sign-up, or an OAuth sign-in that set the name or the photo; other provider details are not part of the snapshot.
        val changed = before == null || before.getNickname() != saved.name || memberEvents.photoUrl(saved.userId) != photo
        if (changed) memberEvents.recordChange(saved.userId)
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

    override fun findRestorable(
        email: String,
        since: Instant,
    ): Restorable? =
        userJpaRepository.findRestorable(email, since)?.let { Restorable(it.getId(), SupportedLocale.ofStored(it.getLocale())) }

    override fun lockActive(userId: IdType): Boolean = identities.lockActive(userId) != null

    // The converter's column form: the lowercase name.
    override fun unlinkIdentity(
        userId: IdType,
        provider: ProviderKey,
    ): Boolean = memberEvents.recordingPhoto(userId) { identities.deleteIdentity(userId, provider.name.lowercase()) } == 1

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

    override fun resetPassword(
        userId: IdType,
        oldHash: String,
        newHash: String,
        at: Instant,
    ): PasswordReset? {
        // The row lock makes a provider being linked finish first, so it is read below.
        if (!lockActive(userId)) return null
        val verified = userJpaRepository.findByUserId(userId)?.emailVerifiedAt != null
        if (identities.resetPassword(userId, oldHash, newHash, at) != 1) return null
        val removed = if (verified) 0 else memberEvents.recordingPhoto(userId) { identities.deleteLinked(userId) }
        return PasswordReset(identitiesRemoved = removed)
    }

    override fun verifyEmail(
        userId: IdType,
        at: Instant,
    ): Boolean = identities.verifyEmail(userId, at) == 1

    override fun existsActiveAdmin(): Boolean = userJpaRepository.existsByRoleAndSuspendedAtIsNull(AdminAccount.ROLE)

    override fun hasAnyUser(): Boolean = userJpaRepository.countIncludingDeleted() > 0

    override fun deleteById(id: IdType): Boolean = userJpaRepository.softDeleteById(id) == 1 && memberEvents.recordChange(id)

    override fun restoreWithdrawn(
        userId: IdType,
        since: Instant,
    ): Boolean = userJpaRepository.restoreWithdrawn(userId, since) == 1 && memberEvents.recordChange(userId)

    // The public snapshot has no language, so only a new nickname is recorded.
    override fun updateProfile(
        userId: IdType,
        nickname: String?,
        locale: SupportedLocale?,
    ): Boolean =
        userJpaRepository.updateProfile(userId, nickname, locale?.tag, Instant.now()) == 1 &&
            (nickname == null || memberEvents.recordChange(userId))

    override fun republishAfter(
        after: IdType?,
        limit: Int,
    ): IdType? {
        val ids = memberEventJpaRepository.idsAfter(after.orEmpty(), limit)
        // A member purged since the ids were read is skipped: its purge recorded its last snapshot.
        ids.forEach { memberEvents.recordChange(it) }
        return ids.lastOrNull()
    }

    override fun purgeWithdrawnBefore(
        cutoff: Instant,
        limit: Int,
    ): Int {
        val candidates = userJpaRepository.findWithdrawnBefore(cutoff, limit)
        if (candidates.isEmpty()) return 0
        val members = userJpaRepository.lockWithdrawn(candidates, cutoff)
        if (members.isEmpty()) return 0
        members.forEach { memberEvents.recordPurge(it) }
        val ids = members.map { it.getId() }
        userJpaRepository.deleteProviders(ids)
        userJpaRepository.deletePushSubscriptions(ids)
        notifications.deleteByUsers(ids)
        recoveryCodes.deleteByUsers(ids)
        userJpaRepository.deleteConsents(ids)
        return userJpaRepository.deleteWithdrawn(ids, cutoff)
    }
}
