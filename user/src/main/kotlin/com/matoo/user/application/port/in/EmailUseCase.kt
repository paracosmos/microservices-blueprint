package com.matoo.user.application.port.`in`

import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.notification.EmailMessage

/** Writes and sends each kind of mail in the language of the member it goes to. */
interface EmailUseCase {
    suspend fun send(message: EmailMessage)

    suspend fun sendCommentNotificationMail(
        to: String,
        locale: SupportedLocale,
        receiverName: String,
        commenterName: String,
        postUrl: String,
    )

    suspend fun sendAccountRecoveryMail(
        to: String,
        locale: SupportedLocale,
        code: String,
    )

    suspend fun sendPasswordResetMail(
        to: String,
        locale: SupportedLocale,
        code: String,
    )

    /** Tells the member that a mailed code changed the password. */
    suspend fun sendPasswordChangedMail(
        to: String,
        locale: SupportedLocale,
    )

    /** Mails the code that links an email and password sign-in. */
    suspend fun sendLocalLinkCodeMail(
        to: String,
        locale: SupportedLocale,
        code: String,
    )

    /** Tells the member that an email and password sign-in was added. */
    suspend fun sendLocalLinkedMail(
        to: String,
        locale: SupportedLocale,
    )

    /** Mails the [link] that verifies the address. */
    suspend fun sendEmailVerificationMail(
        to: String,
        locale: SupportedLocale,
        link: String,
    )
}
