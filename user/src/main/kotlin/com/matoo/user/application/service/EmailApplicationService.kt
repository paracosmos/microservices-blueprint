package com.matoo.user.application.service

import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.out.EmailSenderPort
import com.matoo.user.application.port.out.TemplateRendererPort
import com.matoo.user.domain.model.notification.EmailMessage
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service

@Service
class EmailApplicationService(
    @Qualifier("emailSender")
    private val emailSender: EmailSenderPort,
    private val templateRenderer: TemplateRendererPort,
) : EmailUseCase {
    override suspend fun send(message: EmailMessage) {
        emailSender.send(message)
    }

    override suspend fun sendCommentNotificationMail(
        to: String,
        receiverName: String,
        commenterName: String,
        postUrl: String,
    ) {
        val html =
            templateRenderer.render(
                template = "mail/comment-notification",
                variables =
                    mapOf(
                        "receiverName" to receiverName,
                        "commenterName" to commenterName,
                        "postUrl" to postUrl,
                    ),
            )
        emailSender.send(
            EmailMessage(
                to = to,
                subject = "댓글이 달렸어요",
                body = html,
                isHtml = true,
            ),
        )
    }

    override suspend fun sendAccountRecoveryMail(
        to: String,
        code: String,
    ) = sendTemplate(to, "계정 복구 코드", "mail/account-recovery", mapOf("code" to code))

    override suspend fun sendPasswordResetMail(
        to: String,
        code: String,
    ) = sendTemplate(to, "비밀번호 재설정 코드", "mail/password-reset", mapOf("code" to code))

    override suspend fun sendPasswordChangedMail(to: String) = sendTemplate(to, "비밀번호가 변경되었습니다", "mail/password-changed", emptyMap())

    override suspend fun sendLocalLinkCodeMail(
        to: String,
        code: String,
    ) = sendTemplate(to, "로그인 수단 추가 코드", "mail/local-link-code", mapOf("code" to code))

    override suspend fun sendLocalLinkedMail(to: String) = sendTemplate(to, "이메일·비밀번호 로그인이 추가되었습니다", "mail/local-linked", emptyMap())

    override suspend fun sendEmailVerificationMail(
        to: String,
        link: String,
    ) = sendTemplate(to, "이메일 주소를 인증해 주세요", "mail/email-verification", mapOf("link" to link))

    private suspend fun sendTemplate(
        to: String,
        subject: String,
        template: String,
        variables: Map<String, String>,
    ) {
        val html = templateRenderer.render(template = template, variables = variables)
        emailSender.send(EmailMessage(to = to, subject = subject, body = html, isHtml = true))
    }
}
