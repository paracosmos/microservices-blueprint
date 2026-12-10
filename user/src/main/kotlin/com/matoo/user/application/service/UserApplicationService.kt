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
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.PasswordChange
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.model.toView
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.out.TermsPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.terms.ConsentAction
import com.matoo.user.domain.model.user.User
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    // Password hashing is CPU work; it runs here, off the event loop.
    private val hashing: CoroutineDispatcher = Dispatchers.Default,
) : UserUseCase {
    override suspend fun signupLocal(command: LocalSignupCommand): MemberView {
        val email = normalize(command.email)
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
                name = command.name?.trim(),
            )
        val encoded = withContext(hashing) { passwordEncoder.encode(command.password) }
        user.registerLocal(encodedPassword = checkNotNull(encoded))
        try {
            // Make check-then-act (findByEmail + save) atomic in one tx to close the two-connection window.
            txExecutor.tx {
                val existing = userQueryPort.findByEmail(email)
                // COMPROMISE (no email verification): 409 tells the caller that the email is registered.
                // OWASP's Authentication Cheat Sheet answers the same way for new and taken emails and
                // sends a mail instead. The edge limits sign-ups per client address to slow harvesting.
                requireStatus(existing == null, ErrorCode.CONFLICT) { "EMAIL_ALREADY_REGISTERED" }
                userCommandPort.save(user)
                // The consents are recorded in the member's own transaction.
                val agreed = command.consents.termsIds.map { it to ConsentAction.AGREED }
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
        if (passwordEncoder.upgradeEncoding(stored)) {
            // A bcrypt hash from an earlier version: store Argon2id now that the password is known,
            // so the hash also works on the Rust services and costs the same as the dummy check.
            val upgraded = withContext(hashing) { passwordEncoder.encode(command.password) }
            // Conditional on the hash just checked, so a password change made meanwhile wins.
            txExecutor.tx { userCommandPort.updatePassword(user.userId, stored, checkNotNull(upgraded), null) }
        }
        return user.toQuery()
    }

    override suspend fun signinOAuth(command: OAuthSigninCommand): SigninQuery =
        txExecutor.tx {
            // Make find + conditional save atomic in one tx.
            val user =
                userQueryPort.findByEmail(normalize(command.email))
                    ?: User.create(
                        userId = CoreUtil.generateId(),
                        email = normalize(command.email),
                        name = null,
                    )
            val touched =
                user.registerOAuth(
                    oauthProvider = command.oauthProvider,
                    providerUid = command.providerUid,
                    providerName = command.providerName,
                    providerPicture = command.providerPicture,
                )
            if (touched) {
                userCommandPort.save(user)
            }
            user.toQuery()
        }

    override suspend fun findActive(userId: IdType): SigninQuery? = txExecutor.readTx { userQueryPort.findById(userId) }?.toQuery()

    override suspend fun me(userId: IdType): MemberView =
        txExecutor.readTx { userQueryPort.findById(userId) }?.toView()
            ?: throw DomainException(ErrorCode.NOT_FOUND)

    override suspend fun changePassword(
        userId: IdType,
        current: String,
        new: String,
    ): PasswordChange {
        val stored =
            when (val user = txExecutor.readTx { userQueryPort.findById(userId) }) {
                null -> return PasswordChange.NOT_FOUND
                else -> user.encodedPassword() ?: return PasswordChange.NO_PASSWORD
            }
        if (!withContext(hashing) { passwordEncoder.matches(current, stored) }) {
            return PasswordChange.WRONG_PASSWORD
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

    override suspend fun signoff(userId: IdType) {
        txExecutor.tx { userCommandPort.deleteById(userId) }
    }

    // Restoring is allowed only for the caller's own (X-User-Id) account.
    // The old approach, reviving any email given in the body without authorization, was an account takeover path.
    override suspend fun restore(userId: IdType) {
        txExecutor.tx {
            userQueryPort.restoreByUserId(userId)
        }
    }

    private suspend fun readExistsByEmail(email: String): Boolean = txExecutor.readTx { userQueryPort.existsByEmail(email) }

    private fun User.toQuery() = SigninQuery(userId = userId, email = email, role = role)

    // A hash of a random value, made once, for sign-in attempts with an unknown email.
    private val dummyHash: String by lazy { checkNotNull(passwordEncoder.encode(CoreUtil.generateId())) }

    private companion object {
        fun normalize(email: String): String = email.trim().lowercase()
    }
}
