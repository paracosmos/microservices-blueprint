package com.matoo.user.application.service

import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.out.EmailSenderPort
import com.matoo.user.application.port.out.TemplateRendererPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.notification.EmailMessage
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service

@Service
class EmailApplicationService(
    @Qualifier("emailSender")
    private val emailSender: EmailSenderPort,
    private val templateRenderer: TemplateRendererPort,
) : EmailUseCase {
    /** One kind of mail: the template file in `templates/mail/<language>`, and its subject in each language. */
    private enum class Mail(
        val file: String,
        private val ko: String,
        private val en: String,
    ) {
        COMMENT("comment-notification", "댓글이 달렸어요", "New comment on your post"),
        RECOVERY("account-recovery", "계정 복구 코드", "Your account recovery code"),
        PASSWORD_RESET("password-reset", "비밀번호 재설정 코드", "Your password reset code"),
        PASSWORD_CHANGED("password-changed", "비밀번호가 변경되었습니다", "Your password was changed"),
        LOCAL_LINK_CODE("local-link-code", "로그인 수단 추가 코드", "Your code to add a sign-in method"),
        LOCAL_LINKED("local-linked", "이메일·비밀번호 로그인이 추가되었습니다", "Email and password sign-in was added"),
        VERIFICATION("email-verification", "이메일 주소를 인증해 주세요", "Verify your email address"),
        ;

        fun subject(locale: SupportedLocale): String =
            when (locale) {
                SupportedLocale.KO -> ko
                SupportedLocale.EN -> en
            }
    }

    override suspend fun send(message: EmailMessage) {
        emailSender.send(message)
    }

    override suspend fun sendCommentNotificationMail(
        to: String,
        locale: SupportedLocale,
        receiverName: String,
        commenterName: String,
        postUrl: String,
    ) = sendTemplate(
        to,
        locale,
        Mail.COMMENT,
        mapOf("receiverName" to receiverName, "commenterName" to commenterName, "postUrl" to postUrl),
    )

    override suspend fun sendAccountRecoveryMail(
        to: String,
        locale: SupportedLocale,
        code: String,
    ) = sendTemplate(to, locale, Mail.RECOVERY, mapOf("code" to code))

    override suspend fun sendPasswordResetMail(
        to: String,
        locale: SupportedLocale,
        code: String,
    ) = sendTemplate(to, locale, Mail.PASSWORD_RESET, mapOf("code" to code))

    override suspend fun sendPasswordChangedMail(
        to: String,
        locale: SupportedLocale,
    ) = sendTemplate(to, locale, Mail.PASSWORD_CHANGED, emptyMap())

    override suspend fun sendLocalLinkCodeMail(
        to: String,
        locale: SupportedLocale,
        code: String,
    ) = sendTemplate(to, locale, Mail.LOCAL_LINK_CODE, mapOf("code" to code))

    override suspend fun sendLocalLinkedMail(
        to: String,
        locale: SupportedLocale,
    ) = sendTemplate(to, locale, Mail.LOCAL_LINKED, emptyMap())

    override suspend fun sendEmailVerificationMail(
        to: String,
        locale: SupportedLocale,
        link: String,
    ) = sendTemplate(to, locale, Mail.VERIFICATION, mapOf("link" to link))

    private suspend fun sendTemplate(
        to: String,
        locale: SupportedLocale,
        mail: Mail,
        variables: Map<String, String>,
    ) {
        val html = templateRenderer.render("mail/${locale.tag}/${mail.file}", locale, variables)
        emailSender.send(EmailMessage(to = to, subject = mail.subject(locale), body = html, isHtml = true))
    }
}
