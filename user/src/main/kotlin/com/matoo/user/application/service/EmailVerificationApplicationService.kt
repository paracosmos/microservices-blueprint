package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.TooManyRequestsException
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.EmailVerificationUseCase
import com.matoo.user.application.port.out.TokenIssue
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.application.port.out.VerificationTokenPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Verifies the email of a password sign-up with a link mailed to it. Only the signed-in member confirms: a verified
 * email lets a provider account with the same email link itself, so the link alone must not verify the account.
 */
@Service
class EmailVerificationApplicationService(
    private val tokens: VerificationTokenPort,
    private val userQueryPort: UserQueryPort,
    private val userCommandPort: UserCommandPort,
    private val emailUseCase: EmailUseCase,
    private val changes: MemberChangeLock,
    private val txExecutor: TxExecutor,
    private val notificationProperties: NotificationProperties,
    // Application-lifetime scope (BackgroundTasks), so shutdown waits for a send in flight.
    private val scope: CoroutineScope,
) : EmailVerificationUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    // Not the limit of CodeMailTasks: sign-ups and resends must not crowd out recovery and reset codes.
    private val permits = Semaphore(MAX_IN_FLIGHT)

    private class Mail(
        val to: String,
        val locale: SupportedLocale,
        val link: String,
    )

    override fun signedUp(userId: IdType) {
        if (!permits.tryAcquire()) {
            log.warn("too many mails in flight; verification mail dropped. userId={}", userId)
            return
        }
        launchSend(userId) { prepare(userId) }
    }

    override suspend fun resend(userId: IdType) {
        // Before the limits: a mail that cannot go out must not count.
        if (!permits.tryAcquire()) {
            throw DomainException(ErrorCode.SERVICE_UNAVAILABLE, "too many mails are being sent, try again")
        }
        var launched = false
        try {
            val mail = prepare(userId)
            launchSend(userId) { mail }
            launched = true
        } finally {
            if (!launched) permits.release()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun confirm(
        userId: IdType,
        token: String,
    ) {
        val user = txExecutor.readTx { userQueryPort.findById(userId) } ?: throw invalid()
        if (user.isEmailVerified()) return
        val owner = changes.orUnavailable("the link could not be checked") { tokens.owner(token) }
        val verified =
            owner == userId &&
                txExecutor.tx { userCommandPort.verifyEmail(userId, Instant.now().truncatedTo(ChronoUnit.SECONDS)) }
        if (!verified) throw invalid()
        log.info("email verified. userId={}", userId)
        // One left behind is harmless: it only verifies the same member again.
        try {
            tokens.drop(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.warn("email verified; token not dropped. userId={}", userId, e)
        }
    }

    private suspend fun prepare(userId: IdType): Mail {
        val user = unverified(userId)
        return when (val issued = changes.orUnavailable("the mail limits could not be checked") { tokens.issue(userId) }) {
            is TokenIssue.Wait -> {
                throw TooManyRequestsException(issued.retryAfterSecs, "no verification mail can be sent for now")
            }

            // In the fragment, which browsers keep out of requests and the Referer header.
            is TokenIssue.Issued -> {
                Mail(user.email, user.locale, "${notificationProperties.postUrlBase.trimEnd('/')}/verify-email#token=${issued.token}")
            }
        }
    }

    private suspend fun unverified(userId: IdType): User {
        val user = txExecutor.readTx { userQueryPort.findById(userId) } ?: throw DomainException(ErrorCode.NOT_FOUND)
        if (user.isEmailVerified()) throw DomainException(ErrorCode.CONFLICT, "the email is already verified")
        return user
    }

    /** Sends in the background and gives the permit back. */
    @Suppress("TooGenericExceptionCaught")
    private fun launchSend(
        userId: IdType,
        mail: suspend () -> Mail,
    ) {
        scope
            .launch {
                try {
                    val ready = mail()
                    emailUseCase.sendEmailVerificationMail(ready.to, ready.locale, ready.link)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TooManyRequestsException) {
                    log.warn("verification mail not sent: {}. userId={}", e.message, userId)
                } catch (e: Exception) {
                    log.error("verification mail not sent. userId={}", userId, e)
                }
            }.invokeOnCompletion { permits.release() }
    }

    private fun invalid() = DomainException(ErrorCode.BAD_REQUEST, "invalid email verification")

    companion object {
        const val MAX_IN_FLIGHT = 16
    }
}
