package com.matoo.user.infrastructure.config.webpush

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "webpush")
data class WebPushProperties(
    // Off by default (APP__PUSH__ENABLED); sends are then skipped.
    val enabled: Boolean = false,
    val vapid: Vapid,
) {
    data class Vapid(
        val publicKey: String,
        val privateKey: String,
        val subject: String,
    )
}
