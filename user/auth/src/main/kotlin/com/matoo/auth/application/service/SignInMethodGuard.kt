package com.matoo.auth.application.service

import com.matoo.auth.application.port.out.SignInMethodHoldPort
import com.matoo.core.support.exception.LockedException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/** Refuses new sign-in methods right after a password reset: an access token from before may still be valid. */
@Service
class SignInMethodGuard(
    private val holds: SignInMethodHoldPort,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /** 423 with the time left while the member's hold lasts. */
    suspend fun requireNoHold(memberId: String) {
        val wait = holds.remainingSecs(memberId) ?: return
        logger.info("new sign-in method refused: the password was just reset")
        throw LockedException(wait, "sign-in methods cannot be added right after a password reset")
    }
}
