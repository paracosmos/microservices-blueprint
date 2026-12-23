package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.TooManyRequestsException
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.LocalLinkUseCase
import com.matoo.user.application.port.out.LocalPasswordPort
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.recovery.RecoveryCode
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.temporal.ChronoUnit

/** Links an email and password sign-in to a member who signed up with a provider; the same steps as the Rust user service. */
@Service
class LocalLinkApplicationService(
    @Qualifier("localLinkCodeStore")
    private val codes: RecoveryCodeStorePort,
    private val properties: RecoveryProperties,
    private val userQueryPort: UserQueryPort,
    private val userCommandPort: UserCommandPort,
    private val localPasswordPort: LocalPasswordPort,
    private val changes: MemberChangeLock,
    private val emailUseCase: EmailUseCase,
    private val codeMailTasks: CodeMailTasks,
    private val passwordEncoder: PasswordEncoder,
    private val txExecutor: TxExecutor,
    // Password hashing is CPU work; it runs here, off the event loop.
    private val hashing: CoroutineDispatcher = Dispatchers.Default,
    private val clock: Clock = Clock.systemUTC(),
) : LocalLinkUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    // The mail goes out before the answer, so a failed send can drop the code and the member can ask again.
    @Suppress("TooGenericExceptionCaught")
    override suspend fun sendCode(userId: IdType) {
        val member = target(userId)
        val email = member.email
        val code = RecoveryCode.generate(properties.codeLength)
        if (!changes.orUnavailable(CODE_UNCHECKED) { codes.issue(email, RecoveryCode.hash(code)) }) {
            throw TooManyRequestsException(properties.cooldownSeconds, "a code was sent a moment ago; wait before asking again")
        }
        try {
            emailUseCase.sendLocalLinkCodeMail(to = email, locale = member.locale, code = code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            changes.quietly("the unsent local link code was not dropped") { codes.clear(email) }
            log.error("local link code not sent: member={}", userId, e)
            throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "the code could not be mailed, try again", e)
        }
    }

    override suspend fun checkCode(
        userId: IdType,
        code: String,
    ) {
        val email = target(userId).email
        val matches =
            changes.orUnavailable(CODE_UNCHECKED) {
                val stored = codes.find(email) ?: return@orUnavailable false
                if (codes.incrementAttempts(email) > properties.maxAttempts) {
                    // The counter stays for its window, so asking for a new code does not grant new attempts.
                    codes.invalidate(email)
                    false
                } else {
                    RecoveryCode.matches(normalized(code), stored)
                }
            }
        if (!matches) wrongCode()
    }

    override suspend fun hash(password: String): String = checkNotNull(withContext(hashing) { passwordEncoder.encode(password) })

    override suspend fun link(
        userId: IdType,
        code: String,
        hash: String,
    ) {
        val member = target(userId)
        val email = member.email
        if (!changes.orUnavailable(CODE_UNCHECKED) { codes.consume(email, RecoveryCode.hash(normalized(code))) }) wrongCode()
        val now = clock.instant().truncatedTo(ChronoUnit.SECONDS)
        val linked =
            txExecutor.tx {
                // The same row lock as linking and unlinking a provider.
                val user = if (userCommandPort.lockActive(userId)) userQueryPort.findById(userId) else null
                when {
                    user == null || user.suspended -> {
                        throw DomainException(ErrorCode.UNAUTHORIZED)
                    }

                    user.hasPassword() -> {
                        false
                    }

                    else -> {
                        if (!user.hasProvider(ProviderKey.LOCAL)) {
                            user.registerLocal(hash)
                            userCommandPort.save(user)
                        }
                        localPasswordPort.setFirstPassword(userId, hash, now)
                    }
                }
            }
        if (!linked) alreadyLinked()
        log.info("local sign-in linked: member={}", userId)
        // A security notice waits for its turn instead of being dropped; the link stands either way.
        codeMailTasks.launchInTurn("local link notice") { emailUseCase.sendLocalLinkedMail(email, member.locale) }
    }

    /** An active, unsuspended member without a password. */
    private suspend fun target(userId: IdType): User {
        val user =
            txExecutor.readTx { userQueryPort.findById(userId) }?.takeUnless { it.suspended }
                ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        if (user.hasPassword()) alreadyLinked()
        return user
    }

    private fun normalized(code: String): String = code.trim().uppercase()

    // One answer for every wrong, expired or used-up code.
    private fun wrongCode(): Nothing = throw DomainException(ErrorCode.BAD_REQUEST, "the code is wrong or expired; ask for a new one")

    private fun alreadyLinked(): Nothing = throw DomainException(ErrorCode.CONFLICT, "email and password sign-in is already linked")

    private companion object {
        const val CODE_UNCHECKED = "the code could not be checked"
    }
}
