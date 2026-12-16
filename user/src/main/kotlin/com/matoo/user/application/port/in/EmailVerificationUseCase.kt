package com.matoo.user.application.port.`in`

import com.matoo.core.constant.IdType

interface EmailVerificationUseCase {
    /** Starts mailing the first link to a new password member and returns at once; a failure is only logged. */
    fun signedUp(userId: IdType)

    /**
     * Mails the member a new link. NOT_FOUND for a withdrawn member, CONFLICT when the email is already verified,
     * TooManyRequestsException too soon after the last mail or over a daily limit, SERVICE_UNAVAILABLE when the
     * limits cannot be checked or too many mails are being sent.
     */
    suspend fun resend(userId: IdType)

    /**
     * Marks the email of [userId] verified. Every token not issued to that member fails as the same BAD_REQUEST;
     * a member already verified succeeds with any token.
     */
    suspend fun confirm(
        userId: IdType,
        token: String,
    )
}
