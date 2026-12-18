package com.matoo.auth.application.service

import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.MfaChallenge
import com.matoo.auth.application.port.out.MfaStorePort
import com.matoo.auth.application.port.out.SecretSealerPort
import com.matoo.auth.application.port.out.SignInThrottlePort
import com.matoo.auth.application.port.out.StoredTotp
import com.matoo.auth.application.port.out.ThrottleKey
import com.matoo.auth.domain.model.MfaPending
import com.matoo.auth.domain.service.RecoveryCodes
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
 * first, constant-time compare, each step and recovery code accepted once) and the step-up before sensitive changes.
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
    suspend fun totpEnabled(memberId: String): Boolean = enabled && memberPort.mfaAccount(memberId)?.totp != null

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

    /** Counts an attempt for the member; 429 past the limit. */
    suspend fun countAttempt(memberId: String) {
        throttle.attempt(ThrottleKey.Mfa(memberId))?.let { wait ->
            logger.info("one-time code refused: too many attempts")
            throw TooManyRequestsException(wait, "too many wrong one-time codes, try again later")
        }
    }

    /** Forgets the member's attempts after a right code. */
    suspend fun resetAttempts(memberId: String) {
        runCatching { throttle.reset(ThrottleKey.Mfa(memberId)) }.onFailure { logger.warn("one-time code counter not reset", it) }
    }

    /**
     * Whether [code] is right: six digits against the member's [stored] secret, anything else as a recovery
     * code. Counts the attempt first (429 past the limit), then spends what matched: the step, with every
     * earlier one, or the recovery code.
     */
    suspend fun check(
        memberId: String,
        stored: StoredTotp,
        code: String,
    ): Boolean {
        countAttempt(memberId)
        val right =
            if (Totp.isCode(code)) {
                val secret =
                    checkNotNull(sealer.open(memberId, stored)) {
                        "a stored TOTP secret does not open with the configured keys " +
                            "(APP__AUTH__MFA__ENCRYPTION_KEY, APP__AUTH__MFA__PREVIOUS_KEYS)"
                    }
                val step = Totp.matchingStep(secret, code, Instant.now().epochSecond)
                step != null && memberPort.spendTotpStep(memberId, step).also { if (!it) logger.info("one-time code used again") }
            } else {
                val hash = RecoveryCodes.hashOf(code)
                hash != null && memberPort.spendRecoveryCode(memberId, hash).also { if (it) logger.info("recovery code used") }
            }
        if (right) resetAttempts(memberId)
        return right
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
        val stored = account.totp ?: return
        val problem =
            when {
                code == null -> DomainException(ErrorCode.FORBIDDEN, CODE_REQUIRED, type = CODE_REQUIRED_TYPE)
                !check(memberId, stored, code) -> wrongCode(ErrorCode.FORBIDDEN)
                else -> return
            }
        throw problem
    }

    companion object {
        const val WRONG_CODE = "the one-time code is wrong or was already used"
        const val CODE_REQUIRED = "this change needs a one-time code in X-MFA-Code"

        /** Problem `type` of a step-up that sent no code. */
        const val CODE_REQUIRED_TYPE = "urn:blueprint:problem:mfa-code-required"

        /** Problem `type` of a wrong or used one-time code. */
        const val CODE_WRONG_TYPE = "urn:blueprint:problem:mfa-code-wrong"

        fun wrongCode(status: ErrorCode) = DomainException(status, WRONG_CODE, type = CODE_WRONG_TYPE)
    }
}
