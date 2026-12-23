package com.matoo.user.application.service

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.PasswordReset
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.PasswordResetUseCase
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.recovery.RecoveryCode
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Resets a forgotten password with a mailed code, while signed out; the same steps as the Rust user service. */
@Service
class PasswordResetApplicationService(
    @Qualifier("passwordResetCodeStore")
    private val codes: RecoveryCodeStorePort,
    private val properties: RecoveryProperties,
    private val userQueryPort: UserQueryPort,
    private val userCommandPort: UserCommandPort,
    private val sessionPort: SessionPort,
    private val changes: MemberChangeLock,
    private val emailUseCase: EmailUseCase,
    private val codeMailTasks: CodeMailTasks,
    private val passwordEncoder: PasswordEncoder,
    private val txExecutor: TxExecutor,
    // Application-lifetime scope (BackgroundTasks).
    private val scope: CoroutineScope,
    // Password hashing is CPU work; it runs here, off the event loop.
    private val hashing: CoroutineDispatcher = Dispatchers.Default,
) : PasswordResetUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The member a right code belongs to, and the hash the reset replaces. */
    private class Target(
        val userId: String,
        val oldHash: String,
        val locale: SupportedLocale,
    )

    override suspend fun requestReset(email: String) {
        val address = normalize(email)
        codeMailTasks.launchOrDrop("password reset code") {
            val target = target(address) ?: return@launchOrDrop
            val code = RecoveryCode.generate(properties.codeLength)
            if (codes.issue(address, RecoveryCode.hash(code))) {
                emailUseCase.sendPasswordResetMail(to = address, locale = target.locale, code = code)
            }
        }
    }

    override suspend fun confirmReset(
        email: String,
        code: String,
        newPassword: String,
    ) {
        val address = normalize(email)
        val submitted = code.trim().uppercase()
        checkCode(address, submitted)
        val target = target(address) ?: fail()
        // Its own job: a request dropped midway must not skip the steps after the change.
        scope.async { change(address, RecoveryCode.hash(submitted), target, newPassword) }.await()
    }

    private suspend fun checkCode(
        address: String,
        code: String,
    ) {
        val matches =
            changes.orUnavailable(CODE_UNCHECKED) {
                val stored = codes.find(address) ?: return@orUnavailable false
                if (codes.incrementAttempts(address) > properties.maxAttempts) {
                    // The counter stays for its window, so asking for a new code does not grant new attempts.
                    codes.invalidate(address)
                    false
                } else {
                    RecoveryCode.matches(code, stored)
                }
            }
        if (!matches) fail()
    }

    private suspend fun change(
        address: String,
        codeHash: String,
        target: Target,
        newPassword: String,
    ) {
        val done = changes.oneChangeAtATime(target.userId) { changeLocked(address, codeHash, target, newPassword) }
        resetSignInFailures(target.userId, address)
        log.info("password reset by mail code: member={} identities_removed={}", target.userId, done.identitiesRemoved)
        // A security notice waits for its turn instead of being dropped.
        codeMailTasks.launchInTurn("password change notice") { emailUseCase.sendPasswordChangedMail(address, target.locale) }
    }

    private suspend fun changeLocked(
        address: String,
        codeHash: String,
        target: Target,
        newPassword: String,
    ): PasswordReset {
        // First, so an access token from before cannot add a way to sign in afterwards.
        changes.orUnavailable("the account could not be secured") { sessionPort.holdNewSignInMethods(target.userId) }
        val newHash = checkNotNull(withContext(hashing) { passwordEncoder.encode(newPassword) })
        changes.orUnavailable("sessions could not be ended") { sessionPort.endAll(target.userId) }
        // The code goes before the password: one left behind would reset the password again.
        if (!changes.orUnavailable(CODE_UNCHECKED) { codes.consume(address, codeHash) }) fail()
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val done =
            txExecutor.tx { userCommandPort.resetPassword(target.userId, target.oldHash, newHash, now) }
                ?: throw DomainException(ErrorCode.CONFLICT, "the password was changed meanwhile, try again")
        endSessionsStartedMeanwhile(target.userId)
        return done
    }

    /** Again, for a sign-in with the old password since the first time; the password is stored, so a failure is only logged. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun endSessionsStartedMeanwhile(userId: String) {
        try {
            sessionPort.endAll(userId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.error("password reset; sessions started meanwhile not ended: member={}", userId, e)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun resetSignInFailures(
        userId: String,
        address: String,
    ) {
        try {
            sessionPort.resetSignInFailures(address)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("password reset; sign-in failures not reset: member={}", userId, e)
        }
    }

    private suspend fun target(address: String): Target? =
        txExecutor.readTx { userQueryPort.findByEmail(address) }?.takeUnless { it.suspended }?.let { user ->
            user.encodedPassword()?.let { Target(user.userId, it, user.locale) }
        }

    // Sign-up stores emails trimmed and lower-cased; look them up the same way.
    private fun normalize(email: String): String = email.trim().lowercase()

    // One answer for every wrong email or code, so a caller cannot tell which accounts exist.
    private fun fail(): Nothing = throw DomainException(ErrorCode.BAD_REQUEST, "INVALID_PASSWORD_RESET_REQUEST")

    private companion object {
        const val CODE_UNCHECKED = "the code could not be checked"
    }
}
