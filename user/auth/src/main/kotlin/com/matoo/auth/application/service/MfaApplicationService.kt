package com.matoo.auth.application.service

import com.matoo.auth.application.port.`in`.MfaUseCase
import com.matoo.auth.application.port.`in`.TotpSetup
import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.MfaStorePort
import com.matoo.auth.application.port.out.SecretSealerPort
import com.matoo.auth.domain.service.Totp
import com.matoo.auth.infrastructure.config.AuthProperties
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/** Setup, activation and removal of TOTP, the same rules as the Rust auth module (services/user/auth/src/mfa_http.rs). */
@Service
class MfaApplicationService(
    private val properties: AuthProperties,
    private val guard: MfaGuard,
    private val memberPort: MemberPort,
    private val store: MfaStorePort,
    private val sealer: SecretSealerPort,
) : MfaUseCase {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun setup(memberId: String): TotpSetup {
        requireEnabled()
        val account = memberPort.mfaAccount(memberId) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        if (account.totpSecret != null) throw DomainException(ErrorCode.CONFLICT, "two-step verification is already on")
        val secret = Totp.newSecret()
        val ttl = properties.mfa.enrollSecs
        store.saveEnrollment(memberId, sealer.seal(memberId, secret), ttl)
        return TotpSetup(
            secret = Totp.base32(secret),
            otpauthUri = Totp.uri(properties.mfa.issuer, account.email ?: memberId, secret),
            expiresIn = ttl,
        )
    }

    override suspend fun activate(
        memberId: String,
        code: String,
    ) {
        requireEnabled()
        val sealed =
            store.enrollment(memberId)
                ?: throw DomainException(ErrorCode.CONFLICT, "no setup waits for a code; start the setup again")
        if (!guard.check(memberId, sealed, code)) throw DomainException(ErrorCode.FORBIDDEN, MfaGuard.WRONG_CODE)
        if (!memberPort.setTotpSecret(memberId, sealed)) throw DomainException(ErrorCode.UNAUTHORIZED)
        runCatching { store.endEnrollment(memberId) }.onFailure { logger.warn("TOTP setup left in Redis until it expires", it) }
        logger.info("TOTP turned on")
    }

    override suspend fun disable(
        memberId: String,
        code: String?,
    ) {
        requireEnabled()
        val account = memberPort.mfaAccount(memberId) ?: throw DomainException(ErrorCode.UNAUTHORIZED)
        if (account.totpSecret == null) throw DomainException(ErrorCode.CONFLICT, "two-step verification is already off")
        guard.stepUp(memberId, code)
        if (!memberPort.setTotpSecret(memberId, null)) throw DomainException(ErrorCode.UNAUTHORIZED)
        logger.info("TOTP turned off")
    }

    private fun requireEnabled() {
        if (!guard.enabled) throw DomainException(ErrorCode.NOT_FOUND)
    }
}
