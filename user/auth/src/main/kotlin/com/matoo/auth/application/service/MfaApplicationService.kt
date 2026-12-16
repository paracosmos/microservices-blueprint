package com.matoo.auth.application.service

import com.matoo.auth.application.port.`in`.MfaUseCase
import com.matoo.auth.application.port.`in`.TotpSetup
import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.MfaStorePort
import com.matoo.auth.application.port.out.SecretSealerPort
import com.matoo.auth.application.port.out.StoredTotp
import com.matoo.auth.domain.service.RecoveryCodes
import com.matoo.auth.domain.service.Totp
import com.matoo.auth.infrastructure.config.AuthProperties
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Instant

/** Setup, activation and removal of TOTP, the same rules as the Rust auth module (services/user/auth/src/mfa_http.rs). */
@Service
class MfaApplicationService(
    private val properties: AuthProperties,
    private val guard: MfaGuard,
    private val memberPort: MemberPort,
    private val store: MfaStorePort,
    private val sealer: SecretSealerPort,
    private val signInMethodGuard: SignInMethodGuard,
) : MfaUseCase {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun setup(memberId: String): TotpSetup {
        requireEnabled()
        signInMethodGuard.requireNoHold(memberId)
        val account = memberPort.mfaAccount(memberId) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        if (account.totp != null) throw DomainException(ErrorCode.CONFLICT, "two-step verification is already on")
        val secret = Totp.newSecret()
        val ttl = properties.mfa.enrollSecs
        store.saveEnrollment(memberId, sealer.seal(memberId, secret).sealed, ttl)
        return TotpSetup(
            secret = Totp.base32(secret),
            otpauthUri = Totp.uri(properties.mfa.issuer, account.email ?: memberId, secret),
            expiresIn = ttl,
        )
    }

    override suspend fun activate(
        memberId: String,
        code: String,
    ): List<String> {
        requireEnabled()
        val startAgain = { DomainException(ErrorCode.CONFLICT, "no setup waits for a code; start the setup again") }
        // Sealed by setup with the key current then; a rotation since means a new setup.
        val stored = StoredTotp(store.enrollment(memberId) ?: throw startAgain(), sealer.currentVersion)
        val secret = sealer.open(memberId, stored) ?: throw startAgain()
        guard.countAttempt(memberId)
        val step =
            Totp.matchingStep(secret, code, Instant.now().epochSecond)
                ?: throw DomainException(ErrorCode.FORBIDDEN, MfaGuard.WRONG_CODE)
        guard.resetAttempts(memberId)
        val issued = RecoveryCodes.issue()
        // Last, so a reset since the setup is seen.
        signInMethodGuard.requireNoHold(memberId)
        if (!memberPort.enableTotp(memberId, stored, step, issued.hashes)) {
            throw DomainException(ErrorCode.CONFLICT, "two-step verification is already on")
        }
        runCatching { store.endEnrollment(memberId) }.onFailure { logger.warn("TOTP setup left in Redis until it expires", it) }
        logger.info("TOTP turned on")
        return issued.codes
    }

    override suspend fun disable(
        memberId: String,
        code: String?,
    ) {
        requireEnabled()
        val alreadyOff = { DomainException(ErrorCode.CONFLICT, "two-step verification is already off") }
        val account = memberPort.mfaAccount(memberId) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        if (account.totp == null) throw alreadyOff()
        guard.stepUp(memberId, code)
        if (!memberPort.disableTotp(memberId)) throw alreadyOff()
        logger.info("TOTP turned off")
    }

    override suspend fun regenerateRecoveryCodes(
        memberId: String,
        code: String?,
    ): List<String> {
        requireEnabled()
        val off = { DomainException(ErrorCode.CONFLICT, "two-step verification is off") }
        val account = memberPort.mfaAccount(memberId) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        if (account.totp == null) throw off()
        guard.stepUp(memberId, code)
        val issued = RecoveryCodes.issue()
        if (!memberPort.replaceRecoveryCodes(memberId, issued.hashes)) throw off()
        logger.info("recovery codes replaced")
        return issued.codes
    }

    private fun requireEnabled() {
        if (!guard.enabled) throw DomainException(ErrorCode.NOT_FOUND)
    }
}
