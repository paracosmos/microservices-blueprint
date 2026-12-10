package com.matoo.user.infrastructure.config.email

import com.matoo.user.adapter.out.client.GmailSmtpEmailClientAdapter
import com.matoo.user.adapter.out.client.SesEmailClientAdapter
import com.matoo.user.application.port.out.EmailSenderPort
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.mail.javamail.JavaMailSender
import software.amazon.awssdk.services.sesv2.SesV2Client

@Configuration
@EnableConfigurationProperties(EmailProperties::class)
class EmailConfig(
    private val props: EmailProperties,
    notification: NotificationProperties,
    environment: Environment,
    @Value("\${spring.mail.password:}") smtpPassword: String,
) {
    init {
        // Same startup checks as the Rust services: mail on needs the account, and links need a real web origin.
        require(!props.enabled || props.smtp.from.isNotBlank()) { "APP__MAIL__ENABLED is true but GMAIL_SMTP_EMAIL is empty" }
        require(!props.enabled || smtpPassword.isNotBlank()) { "APP__MAIL__ENABLED is true but GMAIL_APP_PASSWORD is empty" }
        if (props.enabled && !environment.acceptsProfiles(Profiles.of("local")) && "localhost" in notification.postUrlBase) {
            log.warn("APP__NOTIFICATION__POST_URL_BASE is a localhost URL; notice mail links will not work")
        }
    }

    @Bean("smtpEmailSender")
    @ConditionalOnProperty(prefix = "email.smtp", name = ["enabled"], havingValue = "true")
    fun smtpSender(mailSender: JavaMailSender): EmailSenderPort =
        if (props.enabled) {
            GmailSmtpEmailClientAdapter(
                mailSender = mailSender,
                defaultFrom = props.smtp.from,
            )
        } else {
            mailOff
        }

    @Bean("sesEmailSender")
    @ConditionalOnProperty(prefix = "email.ses", name = ["enabled"], havingValue = "true")
    fun sesSender(ses: SesV2Client): EmailSenderPort =
        if (props.enabled) {
            SesEmailClientAdapter(
                ses = ses,
                defaultFrom = props.ses.from,
            )
        } else {
            mailOff
        }

    // The enabled check runs here, not as a bean condition: a native image fixes bean
    // conditions at build time.
    // Neither the recipient nor the body is logged: the body may hold a recovery code.
    private val mailOff = EmailSenderPort { log.info("Mail is off (APP__MAIL__ENABLED); not sent: {}", it.subject) }

    private companion object {
        private val log = LoggerFactory.getLogger(EmailConfig::class.java)
    }
}
