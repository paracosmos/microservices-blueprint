package com.matoo.user.application.port.`in`

import com.matoo.user.domain.model.notification.EmailMessage

interface EmailUseCase {
    suspend fun send(message: EmailMessage)

    suspend fun sendCommentNotificationMail(
        to: String,
        receiverName: String,
        commenterName: String,
        postUrl: String,
    )

    suspend fun sendAccountRecoveryMail(
        to: String,
        code: String,
    )

    suspend fun sendPasswordResetMail(
        to: String,
        code: String,
    )

    /** Tells the member that a mailed code changed the password. */
    suspend fun sendPasswordChangedMail(to: String)

    /** Mails the code that links an email and password sign-in. */
    suspend fun sendLocalLinkCodeMail(
        to: String,
        code: String,
    )

    /** Tells the member that an email and password sign-in was added. */
    suspend fun sendLocalLinkedMail(to: String)

    /** Mails the [link] that verifies the address. */
    suspend fun sendEmailVerificationMail(
        to: String,
        link: String,
    )
}
