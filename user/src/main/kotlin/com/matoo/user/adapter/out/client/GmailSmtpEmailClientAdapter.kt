package com.matoo.user.adapter.out.client

import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.requireStatus
import com.matoo.user.application.port.out.EmailSenderPort
import com.matoo.user.domain.model.notification.EmailMessage
import jakarta.mail.internet.InternetAddress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper

class GmailSmtpEmailClientAdapter(
    private val mailSender: JavaMailSender,
    private val defaultFrom: InternetAddress,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : EmailSenderPort {
    override suspend fun send(message: EmailMessage) {
        // Map input validation failures to 400 (narrow the type so the global IllegalArgumentException handler does not hide 5xx).
        requireStatus(message.to.isNotBlank(), ErrorCode.BAD_REQUEST) { "EmailMessage.to is blank" }
        requireStatus(message.subject.isNotBlank(), ErrorCode.BAD_REQUEST) { "EmailMessage.subject is blank" }

        withContext(ioDispatcher) {
            val mime = mailSender.createMimeMessage()
            // multipart=true: ready for HTML and attachments (little overhead without attachments)
            val helper = MimeMessageHelper(mime, true, "UTF-8")
            helper.setTo(message.to)
            helper.setSubject(message.subject)
            helper.setText(message.body, message.isHtml)
            // from: message.from first, otherwise defaultFrom
            helper.setFrom(message.from?.takeIf { it.isNotBlank() }?.let(::InternetAddress) ?: defaultFrom)
            message.replyTo?.takeIf { it.isNotBlank() }?.let { helper.setReplyTo(it) }
            mailSender.send(mime)
        }
    }
}
