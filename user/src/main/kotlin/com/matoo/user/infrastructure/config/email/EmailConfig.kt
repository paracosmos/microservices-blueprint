package com.matoo.user.infrastructure.config.email

import com.matoo.user.adapter.out.client.GmailSmtpEmailClientAdapter
import com.matoo.user.adapter.out.client.ResendEmailClientAdapter
import com.matoo.user.adapter.out.client.SesEmailClientAdapter
import com.matoo.user.application.port.out.EmailSenderPort
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import jakarta.mail.internet.AddressException
import jakarta.mail.internet.InternetAddress
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.web.reactive.function.client.WebClient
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
        // Same startup checks as the Rust services: mail on needs the provider's settings, and links need a real web origin.
        if (props.enabled) {
            when (props.provider) {
                EmailProperties.Provider.RESEND -> {
                    requireSet("RESEND_API_KEY", props.resend.apiKey)
                    require(
                        props.resend.apiKey
                            .trim()
                            .all { it in ' '..'~' },
                    ) { "RESEND_API_KEY has characters a header cannot carry" }
                    requireSet("APP__MAIL__FROM", props.from)
                }

                EmailProperties.Provider.GMAIL -> {
                    requireSet("GMAIL_SMTP_EMAIL", props.smtp.from)
                    requireSet("GMAIL_APP_PASSWORD", smtpPassword)
                }
            }
            sender()
            if (!environment.acceptsProfiles(Profiles.of("local")) && "localhost" in notification.postUrlBase) {
                log.warn("APP__NOTIFICATION__POST_URL_BASE is a localhost URL; notice mail links will not work")
            }
        }
    }

    // The provider is picked here, not as a bean condition: a native image fixes bean conditions at build time.
    @Bean("emailSender")
    fun emailSender(
        mailSender: JavaMailSender,
        @Qualifier("externalWebClientBuilder") webClientBuilder: WebClient.Builder,
    ): EmailSenderPort =
        if (!props.enabled) {
            mailOff
        } else {
            when (props.provider) {
                EmailProperties.Provider.RESEND -> {
                    ResendEmailClientAdapter(webClientBuilder, apiKey = props.resend.apiKey.trim(), defaultFrom = props.from.trim())
                }

                EmailProperties.Provider.GMAIL -> {
                    GmailSmtpEmailClientAdapter(mailSender = mailSender, defaultFrom = sender())
                }
            }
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

    /** The configured sender, or the Gmail account; its name is encoded for the mail header. */
    private fun sender(): InternetAddress {
        val (name, value) =
            if (props.from.isNotBlank()) "APP__MAIL__FROM" to props.from else "GMAIL_SMTP_EMAIL" to props.smtp.from
        val parsed =
            try {
                InternetAddress.parse(value.trim()).singleOrNull()?.apply { validate() }
            } catch (e: AddressException) {
                throw IllegalArgumentException("$name is not a mail address: ${e.message}", e)
            }
        requireNotNull(parsed) { "$name must be one mail address" }
        return InternetAddress(parsed.address, parsed.personal, "UTF-8")
    }

    private fun requireSet(
        name: String,
        value: String,
    ) = require(value.isNotBlank()) { "APP__MAIL__ENABLED is true but $name is empty" }

    // Neither the recipient nor the body is logged: the body may hold a code.
    private val mailOff = EmailSenderPort { log.info("Mail is off (APP__MAIL__ENABLED); not sent: {}", it.subject) }

    private companion object {
        private val log = LoggerFactory.getLogger(EmailConfig::class.java)
    }
}
