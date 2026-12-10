package com.matoo.user.application.port.`in`

interface AccountRecoveryUseCase {
    /**
     * Requests recovery of a withdrawn account. If a withdrawn account exists, issues a code (Redis TTL) and sends an email;
     * if it does not exist or is active, does nothing (the adapter returns the uniform response, preventing account enumeration).
     */
    suspend fun requestRecovery(email: String)

    /**
     * Submits a recovery code. Restores the account when the code matches, is consumed once and is within the attempt limit.
     * Every failure is thrown uniformly as [com.matoo.core.support.exception.DomainException] BAD_REQUEST.
     */
    suspend fun confirmRecovery(
        email: String,
        code: String,
    )
}
