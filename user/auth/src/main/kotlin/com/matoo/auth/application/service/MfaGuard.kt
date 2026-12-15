package com.matoo.auth.application.service

import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.MfaChallenge
import com.matoo.auth.application.port.out.MfaStorePort
import com.matoo.auth.application.port.out.SecretSealerPort
import com.matoo.auth.application.port.out.SignInThrottlePort
import com.matoo.auth.application.port.out.ThrottleKey
import com.matoo.auth.domain.model.MfaPending
import com.matoo.auth.domain.service.Totp
import com.matoo.auth.infrastructure.config.AuthProperties
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.TooManyRequestsException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * The checks every TOTP path shares: whether a sign-in must stop for a code, checking a code (attempt counted
 * first, constant-time compare, each step accepted once) and the step-up before sensitive changes.
 */
@Service
class MfaGuard(
    private val properties: AuthProperties,
    private val memberPort: MemberPort,
    private val store: MfaStorePort,
    private val sealer: SecretSealerPort,
    private val throttle: SignInThrottlePort,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    val enabled: Boolean get() = properties.mfa.enabled

    /** Whether the active member has TOTP on; false while MFA is off. */
    suspend fun totpEnabled(memberId: String): Boolean = enabled && memberPort.mfaAccount(memberId)?.totpSecret != null

    /** A token that waits for the code when [memberId] has TOTP on; null when the sign-in may finish now. */
    suspend fun challengeFor(
        memberId: String,
        linkToken: String?,
    ): MfaPending? {
        if (!totpEnabled(memberId)) return null
        val ttl = properties.mfa.challengeSecs
        val token = store.saveChallenge(MfaChallenge(memberId, linkToken), ttl)
        logger.info("first factor passed, one-time code required")
        return MfaPending(token, ttl)
    }

    /**
     * Whether [code] is right for the member's [sealed] secret. Counts the attempt first (429 past the
     * limit), then spends the matching step so a code works once.
     */
    suspend fun check(
        memberId: String,
        sealed: String,
        code: String,
    ): Boolean {
        val key = ThrottleKey.Mfa(memberId)
        throttle.attempt(key)?.let { wait ->
            logger.info("one-time code refused: too many attempts")
            throw TooManyRequestsException(wait, "too many wrong one-time codes, try again later")
        }
        val secret =
            checkNotNull(sealer.open(memberId, sealed)) {
                "a stored TOTP secret does not open with APP__AUTH__MFA__ENCRYPTION_KEY"
            }
        val step = Totp.matchingStep(secret, code, Instant.now().epochSecond) ?: return false
        if (!store.spendStep(memberId, step)) {
            logger.info("one-time code used again")
            return false
        }
        runCatching { throttle.reset(key) }.onFailure { logger.warn("one-time code counter not reset", it) }
        return true
    }

    /**
     * Asks a member with TOTP on for a fresh [code] before a sensitive change (OWASP Multifactor
     * Authentication Cheat Sheet: re-authentication). Members without TOTP, and everyone while MFA is off, pass.
     */
    suspend fun stepUp(
        memberId: String,
        code: String?,
    ) {
        if (!enabled) return
        val account = memberPort.mfaAccount(memberId) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        val sealed = account.totpSecret ?: return
        val detail =
            when {
                code == null -> "this change needs a one-time code in X-MFA-Code"
                !check(memberId, sealed, code) -> WRONG_CODE
                else -> return
            }
        throw DomainException(ErrorCode.FORBIDDEN, detail)
    }

    companion object {
        const val WRONG_CODE = "the one-time code is wrong or was already used"
    }
}
