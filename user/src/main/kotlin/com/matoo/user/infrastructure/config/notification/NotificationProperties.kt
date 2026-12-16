package com.matoo.user.infrastructure.config.notification

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Web origin for the links in mail: /posts/{id} and /verify-email.
 *
 * The default is a placeholder; deployments override it with application.yml `notification.post-url-base`
 * (env APP__NOTIFICATION__POST_URL_BASE). The default exists so binding and context loading
 * do not fail without a value.
 */
@ConfigurationProperties(prefix = "notification")
data class NotificationProperties(
    val postUrlBase: String = "http://localhost:3000",
)
