package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.MemberView
import com.matoo.user.application.model.OAuthSignin
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.PasswordChange
import com.matoo.user.application.model.SignInMethodsView
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.model.supportedLocale
import com.matoo.user.application.model.toView
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.out.TermsPort
import com.matoo.user.application.port.out.UploadedPhotoPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.LinkOutcome
import com.matoo.user.domain.model.user.Nickname
import com.matoo.user.domain.model.user.UnlinkOutcome
import com.matoo.user.domain.model.user.User
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.temporal.ChronoUnit

@Service
class UserApplicationService(
    private val userCommandPort: UserCommandPort,
    private val userQueryPort: UserQueryPort,
    private val passwordEncoder: PasswordEncoder,
    private val txExecutor: TxExecutor,
    private val termsPort: TermsPort,
    private val uploadedPhotos: UploadedPhotoPort,
    // Password hashing is CPU work; it runs here, off the event loop.
    private val hashing: CoroutineDispatcher = Dispatchers.Default,
) : UserUseCase {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun signupLocal(command: LocalSignupCommand): MemberView {
        val email = normalize(command.email)
        val nickname = command.name?.let { validNickname(it) }
        // Reject signup/local for an email that already has an active account (anonymous public endpoint).
        //  - Account with LOCAL: prevents taking over the account by overwriting the password.
        //  - OAuth-only account: prevents attaching (taking over with) a LOCAL password through an anonymous request.
        //    (Linking a local password to an existing account must be a separate authenticated flow.)
        // A soft-deleted account is excluded from findByEmail (@SQLRestriction), so it does not match here;
        // saving a new account then hits the email unique conflict, and the database unique constraint is the last line of defense.
        val user =
            User.create(
                userId = CoreUtil.generateId(),
                email = email,
                name = nickname,
                locale = command.locale,
            )
        val encoded = withContext(hashing) { passwordEncoder.encode(command.password) }
        user.registerLocal(encodedPassword = checkNotNull(encoded))
        try {
            // Make check-then-act (findByEmail + save) atomic in one tx to close the two-connection window.
            txExecutor.tx {
                val existing = userQueryPort.findByEmail(email)
                // COMPROMISE: 409 tells the caller that the email is registered, so that sign-up also works with
                // mail off. OWASP's Authentication Cheat Sheet answers the same way for new and taken emails.
                // The edge limits sign-ups per client address.
                requireStatus(existing == null, ErrorCode.CONFLICT) { "EMAIL_ALREADY_REGISTERED" }
                userCommandPort.save(user)
                // The consents are recorded in the member's own transaction.
                val agreed = command.consents.entries
                if (agreed.isNotEmpty()) termsPort.append(user.userId, 0, agreed, Instant.now().truncatedTo(ChronoUnit.SECONDS))
            }
        } catch (e: DataIntegrityViolationException) {
            // A unique violation surfaces outside the tx block (flush at commit, or the consent flush).
            // The translation and re-query run in a separate readTx, independent of the rolled-back session.
            val exists = readExistsByEmail(user.email)
            requireStatus(!exists, ErrorCode.CONFLICT) { "ACCOUNT_RECOVERY_REQUIRED" }
            throw e
        }
        return user.toView()
    }

    override suspend fun signinLocal(command: LocalSigninCommand): SigninQuery? {
        val user = txExecutor.readTx { userQueryPort.findByEmail(normalize(command.email)) }
        // An unknown email still costs one hash check, so the response time does not tell whether
        // the email is registered (OWASP Authentication Cheat Sheet).
        val stored = user?.encodedPassword()
        val matches = withContext(hashing) { passwordEncoder.matches(command.password, stored ?: dummyHash) }
        if (user == null || stored == null || !matches) {
            return null
        }
        user.requireNotSuspended()
        if (passwordEncoder.upgradeEncoding(stored)) {
            // A bcrypt hash from an earlier version: store Argon2id now that the password is known,
            // so the hash also works on the Rust services and costs the same as the dummy check.
            val upgraded = withContext(hashing) { passwordEncoder.encode(command.password) }
            // Conditional on the hash just checked, so a password change made meanwhile wins.
            txExecutor.tx { userCommandPort.updatePassword(user.userId, stored, checkNotNull(upgraded), null) }
        }
        return user.toQuery()
    }

    override suspend fun signinOAuth(command: OAuthSigninCommand): OAuthSignin {
        val key = command.oauthProvider
        val email = normalize(command.email)
        return try {
            signinOAuthTx(command, key, email)
        } catch (e: DataIntegrityViolationException) {
            // A concurrent first sign-in won the unique keys: use the member it created, or refuse the email.
            txExecutor.readTx { userQueryPort.findByIdentity(key, command.providerUid) }?.let { signedIn(it) }
                ?: run {
                    requireStatus(!readExistsByEmail(email), ErrorCode.CONFLICT) { EMAIL_HELD }
                    // The identity belongs to a withdrawn member (kept until the purge): no sign-in.
                    throw DomainException(ErrorCode.UNAUTHORIZED, "this account cannot sign in", e)
                }
        }
    }

    /**
     * Linking by email is automatic only when both sides verified it: the provider (callers pass only
     * verified emails) and the account (User.isEmailVerified). An account whose email was never verified,
     * such as a password sign-up before its mail is confirmed, could have been registered by someone
     * else first, who would then share the provider account (pre-account hijacking, Sudhodanan and
     * Paverd, USENIX Security 2022). A withdrawn account that still holds the email is never linked.
     */
    private suspend fun signinOAuthTx(
        command: OAuthSigninCommand,
        key: ProviderKey,
        email: String,
    ): OAuthSignin =
        txExecutor.tx {
            // The provider account decides first, so a changed provider email still signs in the same member.
            val linked = userQueryPort.findByIdentity(key, command.providerUid)
            val holder = linked ?: userQueryPort.findByEmail(email)
            // First of all, so that a suspended account gains no sign-in method.
            holder?.requireNotSuspended()
            when {
                linked != null -> {
                    if (linked.registerOAuth(command.oauthProvider, command.providerUid, command.providerName, command.providerPicture)) {
                        userCommandPort.save(linked)
                    }
                    signedIn(linked)
                }

                holder != null && !holder.isEmailVerified() -> {
                    OAuthSignin.LinkRequired(holder.userId)
                }

                holder != null -> {
                    val outcome =
                        holder.linkOAuth(
                            command.oauthProvider,
                            command.providerUid,
                            verifiesEmail = true,
                            providerName = command.providerName,
                            providerPicture = command.providerPicture,
                        )
                    requireStatus(outcome == LinkOutcome.LINKED, ErrorCode.CONFLICT) { PROVIDER_IN_USE }
                    userCommandPort.save(holder)
                    signedIn(holder)
                }

                else -> {
                    requireStatus(!userQueryPort.existsByEmail(email), ErrorCode.CONFLICT) { EMAIL_HELD }
                    val user = User.create(userId = CoreUtil.generateId(), email = email, name = null, locale = command.locale)
                    user.registerOAuth(command.oauthProvider, command.providerUid, command.providerName, command.providerPicture)
                    user.verifyEmail()
                    userCommandPort.save(user)
                    OAuthSignin.SignedIn(user.toQuery())
                }
            }
        }

    override suspend fun linkOAuth(
        userId: IdType,
        command: OAuthSigninCommand,
    ): LinkOutcome {
        val key = command.oauthProvider
        return try {
            txExecutor.tx {
                val owner = userQueryPort.findByIdentity(key, command.providerUid)
                val user = if (userCommandPort.lockActive(userId)) userQueryPort.findById(userId) else null
                when {
                    owner != null && owner.userId != userId -> {
                        LinkOutcome.TAKEN_BY_OTHER
                    }

                    user == null || user.suspended -> {
                        LinkOutcome.NOT_FOUND
                    }

                    else -> {
                        val outcome =
                            user.linkOAuth(
                                command.oauthProvider,
                                command.providerUid,
                                verifiesEmail = normalize(command.email) == user.email,
                                providerName = command.providerName,
                                providerPicture = command.providerPicture,
                            )
                        if (outcome == LinkOutcome.LINKED) userCommandPort.save(user)
                        outcome
                    }
                }
            }
        } catch (e: DataIntegrityViolationException) {
            // A concurrent request linked the identity or this provider first.
            if (txExecutor.readTx { userQueryPort.findByIdentity(key, command.providerUid) }?.userId == userId) {
                LinkOutcome.LINKED
            } else {
                LinkOutcome.TAKEN_BY_OTHER.also { logger.info("link lost a race", e) }
            }
        }
    }

    override suspend fun signInMethods(userId: IdType): SignInMethodsView? =
        txExecutor.readTx { userQueryPort.findById(userId) }?.let { user ->
            SignInMethodsView(
                password = user.hasPassword(),
                emailVerified = user.isEmailVerified(),
                providers = user.oauthProviders().map { it.name.lowercase() },
            )
        }

    override suspend fun unlinkOAuth(
        userId: IdType,
        provider: ProviderKey,
    ): UnlinkOutcome =
        txExecutor.tx {
            // The row lock makes check-then-delete atomic against another unlink of the same member.
            val user = if (userCommandPort.lockActive(userId)) userQueryPort.findById(userId) else null
            when {
                user == null -> UnlinkOutcome.NOT_FOUND
                provider !in user.oauthProviders() -> UnlinkOutcome.NOT_LINKED
                !user.canUnlink(provider) -> UnlinkOutcome.LAST_METHOD
                userCommandPort.unlinkIdentity(userId, provider) -> UnlinkOutcome.REMOVED
                else -> UnlinkOutcome.NOT_LINKED
            }
        }

    override suspend fun findActive(userId: IdType): SigninQuery? =
        txExecutor.readTx { userQueryPort.findById(userId) }?.takeUnless { it.suspended }?.toQuery()

    override suspend fun me(userId: IdType): MemberView =
        txExecutor.readTx { userQueryPort.findById(userId)?.toView(uploadedPhotos.shown(userId)) }
            ?: throw DomainException(ErrorCode.NOT_FOUND)

    override suspend fun changeProfile(
        userId: IdType,
        nickname: String?,
        locale: String?,
    ): MemberView {
        requireStatus(nickname != null || locale != null, ErrorCode.BAD_REQUEST) { "nickname or locale is required" }
        val newNickname = nickname?.let(::validNickname)
        val newLocale = locale?.let(::supportedLocale)
        return txExecutor
            .tx {
                if (!userCommandPort.updateProfile(userId, newNickname, newLocale)) throw DomainException(ErrorCode.NOT_FOUND)
                userQueryPort.findById(userId)?.toView(uploadedPhotos.shown(userId))
            } ?: throw DomainException(ErrorCode.NOT_FOUND)
    }

    override suspend fun republishMembers(): Int {
        var batches = 0
        var last: IdType? = txExecutor.tx { userCommandPort.republishAfter(null, REPUBLISH_BATCH) }
        while (last != null) {
            batches += 1
            val after = last
            last = txExecutor.tx { userCommandPort.republishAfter(after, REPUBLISH_BATCH) }
        }
        return batches
    }

    override suspend fun checkPassword(
        userId: IdType,
        current: String,
    ): PasswordChange? = (verifiedPassword(userId, current) as? Verified.Refused)?.outcome

    override suspend fun changePassword(
        userId: IdType,
        current: String,
        new: String,
    ): PasswordChange {
        val stored =
            when (val verified = verifiedPassword(userId, current)) {
                is Verified.Refused -> return verified.outcome
                is Verified.Right -> verified.hash
            }
        val encoded = checkNotNull(withContext(hashing) { passwordEncoder.encode(new) })
        // Conditional on the hash just checked: a parallel change or a withdrawal wins.
        val changed =
            txExecutor.tx {
                userCommandPort.updatePassword(
                    userId,
                    stored,
                    encoded,
                    Instant.now().truncatedTo(ChronoUnit.SECONDS),
                )
            }
        return if (changed) PasswordChange.CHANGED else PasswordChange.WRONG_PASSWORD
    }

    private sealed interface Verified {
        class Right(
            val hash: String,
        ) : Verified

        class Refused(
            val outcome: PasswordChange,
        ) : Verified
    }

    /** The stored hash once [current] matches it, else why not. */
    private suspend fun verifiedPassword(
        userId: IdType,
        current: String,
    ): Verified {
        val user = txExecutor.readTx { userQueryPort.findById(userId) } ?: return Verified.Refused(PasswordChange.NOT_FOUND)
        val stored = user.encodedPassword() ?: return Verified.Refused(PasswordChange.NO_PASSWORD)
        if (!withContext(hashing) { passwordEncoder.matches(current, stored) }) return Verified.Refused(PasswordChange.WRONG_PASSWORD)
        return Verified.Right(stored)
    }

    private suspend fun readExistsByEmail(email: String): Boolean = txExecutor.readTx { userQueryPort.existsByEmail(email) }

    private fun signedIn(user: User): OAuthSignin {
        user.requireNotSuspended()
        return OAuthSignin.SignedIn(user.toQuery())
    }

    /** Call it only once the credentials are right: a suspension is told only to the member. */
    private fun User.requireNotSuspended() = requireStatus(!suspended, ErrorCode.FORBIDDEN) { "the account is suspended" }

    private fun User.toQuery() = SigninQuery(userId = userId, email = email, role = role)

    // A hash of a random value, made once, for sign-in attempts with an unknown email.
    private val dummyHash: String by lazy { checkNotNull(passwordEncoder.encode(CoreUtil.generateId())) }

    private fun validNickname(raw: String): String =
        Nickname.parseOrNull(raw) ?: throw DomainException(ErrorCode.BAD_REQUEST, "nickname must be 1 to ${Nickname.MAX} characters")

    companion object {
        /** Members recorded per transaction by [republishMembers]. */
        const val REPUBLISH_BATCH = 100

        private const val EMAIL_HELD = "an account with this email already exists; sign in to it instead"
        private const val PROVIDER_IN_USE = "another account of this provider is already linked"

        private fun normalize(email: String): String = email.trim().lowercase()
    }
}
