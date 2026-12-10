package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.core.util.CoreUtil
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.user.User
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

@Service
class UserApplicationService(
    private val userCommandPort: UserCommandPort,
    private val userQueryPort: UserQueryPort,
    private val passwordEncoder: PasswordEncoder,
    private val txExecutor: TxExecutor,
//    @PersistenceContext private val em: EntityManager
) : UserUseCase {
    override suspend fun signupLocal(command: LocalSignupCommand): Boolean {
        // Reject signup/local for an email that already has an active account (anonymous public endpoint).
        //  - Account with LOCAL: prevents taking over the account by overwriting the password.
        //  - OAuth-only account: prevents attaching (taking over with) a LOCAL password through an anonymous request.
        //    (Linking a local password to an existing account must be a separate authenticated flow.)
        // A soft-deleted account is excluded from findByEmail (@SQLRestriction), so it does not match here;
        // saving a new account then hits the email unique conflict, and the database unique constraint is the last line of defense.
        val user =
            User.create(
                userId = CoreUtil.generateId(),
                email = command.email,
                name = command.name,
            )
        user.registerLocal(
            encodedPassword = checkNotNull(passwordEncoder.encode(command.password)),
        )
        try {
            // Make check-then-act (findByEmail + save) atomic in one tx to close the two-connection window.
            txExecutor.tx {
                val existing = userQueryPort.findByEmail(command.email)
                requireStatus(existing == null, ErrorCode.CONFLICT) { "EMAIL_ALREADY_REGISTERED" }
                userCommandPort.save(user)
            }
        } catch (e: DataIntegrityViolationException) {
            // With flush-at-commit, a unique violation surfaces outside the tx block.
            // The translation and re-query run in a separate readTx, independent of the rolled-back session.
            val exists = readExistsByEmail(user.email)
            requireStatus(!exists, ErrorCode.CONFLICT) { "ACCOUNT_RECOVERY_REQUIRED" }
            throw e
        }
        return true
    }

    override suspend fun signinLocal(command: LocalSigninCommand): SigninQuery {
        val user =
            txExecutor.readTx { userQueryPort.findByEmail(command.email) }
                ?: throw DomainException(ErrorCode.NOT_FOUND)
        // Password matching is a pure function, so it is checked outside the tx.
        try {
            user.verifyPassword(
                raw = command.password,
                matcher = { raw, encoded -> passwordEncoder.matches(raw, encoded) },
            )
        } catch (_: IllegalArgumentException) {
            throw DomainException(ErrorCode.UNAUTHORIZED)
        }
        return SigninQuery(
            userId = user.userId,
            email = user.email,
        )
    }

    override suspend fun signinOAuth(command: OAuthSigninCommand): SigninQuery =
        txExecutor.tx {
            // Make find + conditional save atomic in one tx.
            val user =
                userQueryPort.findByEmail(command.email)
                    ?: User.create(
                        userId = CoreUtil.generateId(),
                        email = command.email,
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
            SigninQuery(
                userId = user.userId,
                email = user.email,
            )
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
}
