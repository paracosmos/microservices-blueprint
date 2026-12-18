package com.matoo.auth.application.service

import com.matoo.auth.application.port.`in`.LocalSignInUseCase
import com.matoo.auth.application.port.out.LocalSignInPort
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * The `local` sign-in beside Google and GitHub. A mailed code proves the mailbox again before the password is stored
 * (OWASP Authentication Cheat Sheet: re-authentication for sensitive features).
 */
@Service
class LocalSignInApplicationService(
    private val localSignInPort: LocalSignInPort,
    private val mfaGuard: MfaGuard,
    private val signInMethodGuard: SignInMethodGuard,
) : LocalSignInUseCase {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override suspend fun sendCode(memberId: String) {
        localSignInPort.sendCode(memberId)
        logger.info("local link code sent")
    }

    // The password policy is checked at the boundary, before a code attempt is spent.
    override suspend fun link(
        memberId: String,
        code: String,
        password: String,
        mfaCode: String?,
    ) {
        // The mailed code before the step-up, so a typo does not spend a recovery code.
        localSignInPort.checkCode(memberId, code)
        mfaGuard.stepUp(memberId, mfaCode)
        val hash = localSignInPort.hash(password)
        // Right before the write, as with a provider link.
        signInMethodGuard.requireNoHold(memberId)
        localSignInPort.link(memberId, code, hash)
        logger.info("local sign-in linked")
    }
}
