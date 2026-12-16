package com.matoo.user.infrastructure.config.email

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "email")
data class EmailProperties(
    // Off by default (APP__MAIL__ENABLED); the senders then only log.
    val enabled: Boolean = false,
    val provider: Provider = Provider.RESEND,
    /** Sender, an address or `Name <address>`. Required with Resend; Gmail falls back to its account. */
    val from: String = "",
    val resend: Resend = Resend(),
    val smtp: Smtp,
    val ses: Ses,
) {
    enum class Provider { RESEND, GMAIL }

    data class Resend(
        val apiKey: String = "",
    ) {
        override fun toString(): String = "Resend(apiKey=***)"
    }

    /** [from] is the Gmail account. */
    data class Smtp(
        val from: String,
    )

    data class Ses(
        val from: String,
        val enabled: Boolean = true,
    )
}
