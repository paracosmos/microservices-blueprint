package com.matoo.user.infrastructure.config.email

import com.matoo.user.adapter.out.client.GmailSmtpEmailClientAdapter
import com.matoo.user.adapter.out.client.ResendEmailClientAdapter
import com.matoo.user.application.port.out.EmailSenderPort
import com.matoo.user.domain.model.notification.EmailMessage
import com.matoo.user.infrastructure.config.email.EmailProperties.Provider
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import jakarta.mail.internet.MimeMessage
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.BindException
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import org.springframework.mail.javamail.JavaMailSenderImpl
import org.springframework.mock.env.MockEnvironment
import org.springframework.web.reactive.function.client.WebClient
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The same startup checks as the Rust services. */
class EmailConfigTest {
    private class RecordingMailSender : JavaMailSenderImpl() {
        val sent = mutableListOf<MimeMessage>()

        override fun send(mimeMessage: MimeMessage) {
            mimeMessage.saveChanges()
            sent += mimeMessage
        }
    }

    private fun config(
        provider: Provider,
        from: String = "",
        key: String = "",
        account: String = "",
        password: String = "",
        enabled: Boolean = true,
        postUrlBase: String = "https://web.example",
        profile: String = "prod",
    ) = EmailConfig(
        EmailProperties(
            enabled = enabled,
            provider = provider,
            from = from,
            resend = EmailProperties.Resend(key),
            smtp = EmailProperties.Smtp(account),
            ses = EmailProperties.Ses(from = ""),
        ),
        NotificationProperties(postUrlBase),
        MockEnvironment().apply { setActiveProfiles(profile) },
        password,
    )

    private fun EmailConfig.sender(mail: JavaMailSenderImpl = JavaMailSenderImpl()): EmailSenderPort =
        emailSender(mail, WebClient.builder())

    private fun refusal(build: () -> EmailConfig): String = assertFailsWith<IllegalArgumentException> { build() }.message.orEmpty()

    private fun bind(provider: String): Provider =
        Binder(MapConfigurationPropertySource(mapOf("email.provider" to provider, "email.smtp.from" to "", "email.ses.from" to "")))
            .bind("email", EmailProperties::class.java)
            .get()
            .provider

    @Test
    fun `resend is the default and an unknown provider is refused`() {
        assertEquals(Provider.RESEND, bind(""))
        assertEquals(Provider.RESEND, bind("resend"))
        assertEquals(Provider.GMAIL, bind("gmail"))
        assertFailsWith<BindException> { bind("ses") }
    }

    @Test
    fun `resend needs a key and one sender address`() {
        assertContains(refusal { config(Provider.RESEND, from = "a@example.com") }, "RESEND_API_KEY")
        for (from in listOf(" ", "not an address", "a@example.com, b@example.com", "name-only")) {
            assertContains(refusal { config(Provider.RESEND, from = from, key = "re_test") }, "APP__MAIL__FROM")
        }
        val badKey = refusal { config(Provider.RESEND, from = "a@example.com", key = "re_\nsecret") }
        assertTrue("RESEND_API_KEY" in badKey && "secret" !in badKey)
        assertIs<ResendEmailClientAdapter>(config(Provider.RESEND, from = "블루프린트 <a@example.com>", key = "re_test").sender())
        assertFalse("re_test" in EmailProperties.Resend("re_test").toString())
    }

    @Test
    fun `gmail needs an account and a password`() {
        assertContains(refusal { config(Provider.GMAIL, password = "pw") }, "GMAIL_SMTP_EMAIL")
        assertContains(refusal { config(Provider.GMAIL, account = "a@example.com") }, "GMAIL_APP_PASSWORD")
    }

    @Test
    fun `gmail sends as its account unless told otherwise and encodes a Korean name`() =
        runBlocking {
            for ((from, expected) in listOf(
                "" to "a@example.com",
                "b@example.com" to "b@example.com",
                "블루프린트 <c@example.com>" to "<c@example.com>",
            )) {
                val mail = RecordingMailSender()
                val sender = config(Provider.GMAIL, from = from, account = "a@example.com", password = "pw").sender(mail)
                assertIs<GmailSmtpEmailClientAdapter>(sender)
                sender.send(EmailMessage(to = "k@example.com", subject = "s", body = "b"))
                val header =
                    mail.sent
                        .single()
                        .getHeader("From")
                        .single()
                assertTrue(header.endsWith(expected) && header.all { it.code < 128 }, header)
            }
        }

    @Test
    fun `a localhost link only warns`() {
        for (profile in listOf("prod", "local")) {
            config(Provider.RESEND, from = "a@example.com", key = "re_test", postUrlBase = "http://localhost:3000", profile = profile)
        }
    }

    @Test
    fun `mail off needs no settings and only logs`() =
        runBlocking {
            config(Provider.RESEND, enabled = false).sender().send(EmailMessage(to = "a@example.com", subject = "s", body = "b"))
        }
}
