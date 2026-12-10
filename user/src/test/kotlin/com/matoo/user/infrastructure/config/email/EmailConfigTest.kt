package com.matoo.user.infrastructure.config.email

import com.matoo.user.domain.model.notification.EmailMessage
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.mock.env.MockEnvironment
import kotlin.test.assertFailsWith

/** The same startup checks as the Rust services. */
class EmailConfigTest {
    private fun props(
        enabled: Boolean,
        from: String,
    ) = EmailProperties(enabled = enabled, smtp = EmailProperties.Smtp(from = from), ses = EmailProperties.Ses(from = ""))

    private fun config(
        enabled: Boolean,
        from: String,
        postUrlBase: String = "https://web.example",
        profile: String = "prod",
        password: String = "app-password",
    ) = EmailConfig(
        props(enabled, from),
        NotificationProperties(postUrlBase),
        MockEnvironment().apply { setActiveProfiles(profile) },
        password,
    )

    @Test
    fun `mail on without a sender or password refuses to start`() {
        assertFailsWith<IllegalArgumentException> { config(enabled = true, from = "") }
        assertFailsWith<IllegalArgumentException> { config(enabled = true, from = "a@example.com", password = "") }
    }

    @Test
    fun `mail off or with a sender starts, a localhost link only warns`() {
        config(enabled = false, from = "")
        config(enabled = true, from = "a@example.com", postUrlBase = "http://localhost:3000")
        config(enabled = true, from = "a@example.com", postUrlBase = "http://localhost:3000", profile = "local")
    }

    @Test
    fun `mail off only logs`() =
        runBlocking {
            config(enabled = false, from = "")
                .smtpSender(
                    org.springframework.mail.javamail
                        .JavaMailSenderImpl(),
                ).send(EmailMessage(to = "a@example.com", subject = "s", body = "b"))
        }
}
